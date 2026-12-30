<?php

namespace Tests\Feature;

use Illuminate\Http\Client\Factory;
use Illuminate\Http\Client\Request;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\Log;
use Illuminate\Testing\TestResponse;
use Tests\TestCase;

class AiTest extends TestCase
{
    protected function setUp(): void
    {
        parent::setUp();
        $this->aiKeys(gemini: 'kunci-uji');
        config(['collab.ai.services.gemini.models' => ['model-a', 'model-b'], 'collab.ai.daily_per_user' => 30]);
        Http::preventStrayRequests();
    }

    /** @return array<string, mixed> */
    private function gemini(mixed $answer, string $finish = 'STOP'): array
    {
        return ['candidates' => [['content' => ['parts' => [['text' => is_string($answer) ? $answer : json_encode($answer)]]], 'finishReason' => $finish]]];
    }

    /** @return array<string, mixed> */
    private function chat(mixed $answer, string $finish = 'stop'): array
    {
        return ['choices' => [['message' => ['content' => is_string($answer) ? $answer : json_encode($answer)], 'finish_reason' => $finish]]];
    }

    private function send(string $what, ?array $pages = null, string $language = 'id'): TestResponse
    {
        $pages ??= [['image' => UploadedFile::fake()->image('halaman.jpg', 40, 60)]];

        return $this->post("/api/v1/ai/{$what}", ['language' => $language, 'pages' => $pages], ['Accept' => 'application/json']);
    }

    public function test_pages_are_summarised_and_the_key_travels_only_in_the_header(): void
    {
        Http::fake(['*' => Http::response($this->gemini(['overview' => ' Cara merawat monstera. ', 'points' => ['Siram seminggu sekali', '  ', 'Cahaya tidak langsung']]))]);
        $image = UploadedFile::fake()->image('halaman.jpg', 40, 60);
        $bytes = $image->getContent();

        $this->as($this->user());
        $this->send('summary', [['image' => $image, 'text' => 'teks dari PDF'], ['text' => 'halaman kedua']])->assertOk()
            ->assertExactJson(['overview' => 'Cara merawat monstera.', 'points' => ['Siram seminggu sekali', 'Cahaya tidak langsung'], 'by' => 'Google Gemini', 'left' => 29]);

        Http::assertSent(function (Request $r) use ($bytes) {
            $parts = $r['contents'][0]['parts'];

            return str_contains($r->url(), '/models/model-a:generateContent') && ! str_contains($r->url(), 'kunci-uji') && ! str_contains($r->body(), 'kunci-uji')
                && $r->hasHeader('x-goog-api-key', 'kunci-uji')
                && $parts[1] === ['text' => 'teks dari PDF']
                && $parts[2]['inline_data'] === ['mime_type' => 'image/jpeg', 'data' => base64_encode($bytes)]
                && $parts[4] === ['text' => 'halaman kedua'];
        });
    }

    public function test_cards_point_to_the_page_they_came_from(): void
    {
        Http::fake(['*' => Http::response($this->gemini(['cards' => [
            ['page' => 2, 'front' => 'Rumus luas lingkaran?', 'back' => 'L = πr²'],
            ['page' => 9, 'front' => 'Halaman ngawur', 'back' => 'tetap dipakai'],
            ['page' => 1, 'front' => 'Tanpa jawaban', 'back' => ''],
            'bukan kartu',
        ]]))]);

        $this->as($this->user());
        $this->send('cards', [['text' => 'satu'], ['text' => 'dua']])->assertOk()->assertJsonPath('cards', [
            ['page' => 1, 'front' => 'Rumus luas lingkaran?', 'back' => 'L = πr²'],
            ['page' => 1, 'front' => 'Halaman ngawur', 'back' => 'tetap dipakai'],
        ]);
    }

    public function test_the_next_model_takes_over_when_one_is_used_up_or_gone(): void
    {
        foreach ([429, 404, 503] as $status) {
            Http::swap(new Factory);
            Http::fake([
                '*model-a*' => Http::response(['error' => ['status' => 'X']], $status),
                '*model-b*' => Http::response($this->gemini(['overview' => 'Dari model kedua', 'points' => []])),
            ]);
            $this->as($this->user());
            $this->send('summary')->assertOk()->assertJsonPath('overview', 'Dari model kedua');
        }
    }

    public function test_a_backup_service_takes_over_and_gets_only_its_own_key(): void
    {
        $this->aiKeys(gemini: 'kunci-uji', groq: 'kunci-groq', openrouter: 'kunci-or');
        Http::fake([
            '*googleapis*' => Http::response(['error' => ['status' => 'RESOURCE_EXHAUSTED']], 429),
            '*groq*' => Http::response($this->chat("```json\n{\"overview\": \"Luas = πr²\\u007f\", \"points\": [\"satu\"]}\n```")),
        ]);
        $image = UploadedFile::fake()->image('halaman.jpg', 40, 60);
        $data = 'data:image/jpeg;base64,'.base64_encode($image->getContent());
        $this->as($this->user());
        $this->send('summary', [['image' => $image, 'text' => 'teks dari PDF']])->assertOk()
            ->assertExactJson(['overview' => 'Luas = πr²', 'points' => ['satu'], 'by' => 'Groq', 'left' => 29]);

        Http::assertSent(fn (Request $r) => str_contains($r->url(), 'groq.com') && $r->hasHeader('Authorization', 'Bearer kunci-groq') && ! str_contains($r->body(), 'kunci')
            && $r['messages'][1]['content'][1] === ['type' => 'text', 'text' => 'teks dari PDF']
            && $r['messages'][1]['content'][2] === ['type' => 'image_url', 'image_url' => ['url' => $data]]);
        Http::assertNotSent(fn (Request $r) => str_contains($r->url(), 'openrouter'));
    }

    public function test_a_service_that_takes_fewer_pages_is_passed_over(): void
    {
        $this->aiKeys(groq: 'kunci-groq', openrouter: 'kunci-or');
        Http::fake(['*openrouter*' => Http::response($this->chat(['cards' => [['page' => 4, 'front' => 'T', 'back' => 'J']]]))]);
        $pages = fn (int $n) => array_map(fn () => ['image' => UploadedFile::fake()->image('halaman.jpg', 40, 60)], range(1, $n));
        $this->as($this->user());
        $this->send('cards', $pages(4))->assertOk()->assertExactJson(['cards' => [['page' => 3, 'front' => 'T', 'back' => 'J']], 'by' => 'OpenRouter', 'left' => 29]);

        $this->aiKeys(groq: 'kunci-groq');
        $this->send('cards', $pages(4))->assertStatus(502)->assertJsonPath('code', 'ai_incomplete');
        Http::assertSentCount(1);
    }

    public function test_backup_problems_are_told_apart(): void
    {
        $this->aiKeys(openrouter: 'kunci-or');
        config(['collab.ai.services.openrouter.models' => ['model-c']]);
        $this->as($this->user());
        $cases = [
            [Http::response(['error' => ['code' => 429, 'message' => 'Rate limit exceeded: free-models-per-day']], 429), 'ai_quota'],
            [Http::response(['error' => ['code' => 'rate_limit_exceeded', 'message' => 'Limit reached on requests per day (RPD)']], 429), 'ai_quota'],
            [Http::response(['error' => ['code' => 'rate_limit_exceeded', 'message' => 'Request too large']], 413), 'ai_incomplete'],
            // OpenRouter also reports trouble of the model behind it with a 200.
            [Http::response(['error' => ['code' => 502, 'message' => 'Provider returned error']]), 'ai_busy'],
            [Http::response($this->chat(['points' => ['tanpa ringkasan']])), 'ai_incomplete'],
            [Http::response($this->chat('Maaf, tidak bisa.')), 'ai_incomplete'],
            [Http::response($this->chat('', 'content_filter')), 'ai_blocked'],
            [Http::response(['error' => ['code' => 401]], 401), 'ai_off'],
        ];
        foreach ($cases as [$answer, $code]) {
            Http::swap(new Factory);
            Http::fake(['*' => $answer]);
            $this->travel(1)->minutes();
            $this->send('summary')->assertJsonPath('code', $code);
        }
    }

    public function test_google_problems_become_clear_messages_and_do_not_use_up_the_daily_share(): void
    {
        $this->as($this->user());
        $perDay = ['error' => ['status' => 'RESOURCE_EXHAUSTED', 'details' => [['violations' => [['quotaId' => 'GenerateRequestsPerDayPerProjectPerModel-FreeTier']]]]]];
        $cases = [
            [Http::response($perDay, 429), 503, 'ai_quota'],
            [Http::response(['error' => ['status' => 'RESOURCE_EXHAUSTED']], 429), 503, 'ai_busy'],
            [Http::response('', 500), 503, 'ai_busy'],
            [Http::failedConnection(), 503, 'ai_busy'],
            [Http::response(['error' => ['status' => 'UNAUTHENTICATED']], 401), 503, 'ai_off'],
        ];
        foreach ($cases as [$answer, $status, $code]) {
            Http::swap(new Factory);
            Http::fake(['*' => $answer]);
            $this->send('summary')->assertStatus($status)->assertJsonPath('code', $code);
        }

        Http::swap(new Factory);
        Http::fake(['*' => Http::response($this->gemini(['overview' => 'Ada', 'points' => []]))]);
        $this->travel(2)->minutes();
        $this->send('summary')->assertOk()->assertJsonPath('left', 29);
    }

    public function test_refused_and_broken_answers_are_reported(): void
    {
        $this->as($this->user());
        $cases = [
            [['promptFeedback' => ['blockReason' => 'SAFETY']], 422, 'ai_blocked'],
            [$this->gemini('', 'PROHIBITED_CONTENT'), 422, 'ai_blocked'],
            [$this->gemini('{"overview": "terpot', 'MAX_TOKENS'), 502, 'ai_incomplete'],
            [$this->gemini('bukan json'), 502, 'ai_incomplete'],
        ];
        foreach ($cases as [$answer, $status, $code]) {
            Http::swap(new Factory);
            Http::fake(['*' => Http::response($answer)]);
            $this->send('summary')->assertStatus($status)->assertJsonPath('code', $code);
        }
    }

    public function test_nothing_from_the_pages_reaches_the_log(): void
    {
        $log = Log::spy();
        Http::fake(['*' => Http::response(['error' => ['status' => 'INVALID_ARGUMENT', 'message' => 'isi rahasia']], 400)]);

        $this->as($this->user());
        $this->send('summary', [['text' => 'isi rahasia']])->assertStatus(503);

        $log->shouldHaveReceived('warning')->once()->withArgs(fn (string $message, array $context) => ! str_contains($message.json_encode($context), 'rahasia') && ! str_contains(json_encode($context), 'kunci-uji'));
    }

    public function test_everyone_has_their_own_daily_share(): void
    {
        config(['collab.ai.daily_per_user' => 2]);
        Http::fake(['*' => Http::response($this->gemini(['cards' => []]))]);
        $this->as($this->user());

        $this->send('cards')->assertOk()->assertJsonPath('left', 1);
        $this->send('cards')->assertOk()->assertJsonPath('left', 0);
        $this->send('cards')->assertTooManyRequests()->assertJsonPath('code', 'ai_daily');
        Http::assertSentCount(2);

        $this->as($this->user());
        $this->send('cards')->assertOk();
        $this->travel(1)->days();
        $this->send('cards')->assertOk()->assertJsonPath('left', 1);
    }

    public function test_the_key_can_be_tried_from_the_terminal(): void
    {
        Http::fake(['*' => Http::response($this->gemini(['overview' => 'Air mendidih pada 100 °C.', 'points' => []]))]);
        $this->artisan('collab:tes-ai')->expectsOutputToContain('Air mendidih')->assertSuccessful();

        Http::swap(new Factory);
        Http::fake(['*' => Http::response(['error' => ['status' => 'UNAUTHENTICATED']], 401)]);
        $this->artisan('collab:tes-ai')->expectsOutputToContain('Google Gemini menolak kuncinya')->assertFailed();

        $this->aiKeys(gemini: 'kunci-uji', groq: 'kunci-groq');
        Http::swap(new Factory);
        Http::fake(['*groq*' => Http::response(['error' => ['message' => 'Limit reached']], 429)]);
        $this->artisan('collab:tes-ai groq')->expectsOutputToContain('Groq: AI sedang ramai')->assertSuccessful();
        Http::assertSentCount(1);

        $this->aiKeys();
        $this->artisan('collab:tes-ai')->expectsOutputToContain('masih kosong')->assertFailed();
    }

    /** @param  array<string, mixed>  $data */
    private function draw(array $data): TestResponse
    {
        return $this->post('/api/v1/ai/diagram', $data + ['language' => 'id', 'kind' => 'auto'], ['Accept' => 'application/json']);
    }

    public function test_a_typed_request_becomes_a_diagram_and_broken_parts_are_left_out(): void
    {
        Http::fake(['*' => Http::response($this->gemini([
            'kind' => 'flow', 'title' => " Menyeduh\nkopi ",
            'nodes' => [
                ['id' => 'a', 'text' => 'Mulai', 'step' => 'start', 'time' => ''],
                ['id' => 'b', 'text' => 'Air sudah panas?', 'step' => 'decision', 'time' => ''],
                ['id' => 3, 'text' => 'Seduh', 'step' => 'ngawur'],
                ['id' => 'a', 'text' => 'Kembar', 'step' => 'step', 'time' => ''],
                ['id' => 'd', 'text' => '  ', 'step' => 'end', 'time' => ''],
                'bukan kotak',
            ],
            'links' => [
                ['from' => 'a', 'to' => 'b', 'label' => 'lanjut'],
                ['from' => 'b', 'to' => 3, 'label' => 'Ya'],
                ['from' => 'b', 'to' => 3, 'label' => 'dua kali'],
                ['from' => 'b', 'to' => 'b', 'label' => 'ke diri sendiri'],
                ['from' => 'b', 'to' => 'd', 'label' => 'ke kotak yang dibuang'],
            ],
        ]))]);

        $this->as($this->user());
        $this->draw(['prompt' => 'Cara menyeduh kopi'])->assertOk()->assertExactJson([
            'kind' => 'flow', 'title' => 'Menyeduh kopi',
            'nodes' => [
                ['id' => 'a', 'text' => 'Mulai', 'step' => 'start', 'time' => ''],
                ['id' => 'b', 'text' => 'Air sudah panas?', 'step' => 'decision', 'time' => ''],
                ['id' => '3', 'text' => 'Seduh', 'step' => 'step', 'time' => ''],
            ],
            'links' => [['from' => 'a', 'to' => 'b', 'label' => ''], ['from' => 'b', 'to' => '3', 'label' => 'Ya']],
            'by' => 'Google Gemini', 'left' => 29,
        ]);
        Http::assertSent(fn (Request $r) => count($r['contents'][0]['parts']) === 1 && str_contains($r['contents'][0]['parts'][0]['text'], 'Cara menyeduh kopi')
            && $r['generationConfig']['responseJsonSchema']['properties']['kind']['enum'] === ['flow', 'mind', 'timeline']);
    }

    public function test_a_diagram_can_come_from_pages_and_keeps_the_kind_that_was_asked_for(): void
    {
        Http::fake(['*' => Http::response($this->gemini(['kind' => 'flow', 'title' => '', 'nodes' => array_map(fn (int $i) => ['id' => "n{$i}", 'text' => "Tahun {$i}", 'step' => 'step', 'time' => "19{$i}"], range(10, 60))]))]);

        $this->as($this->user());
        $this->draw(['kind' => 'timeline', 'pages' => [['text' => 'Sejarah kereta api']]])->assertOk()->assertJsonPath('kind', 'timeline')->assertJsonCount(24, 'nodes');
        Http::assertSent(fn (Request $r) => $r['contents'][0]['parts'][1] === ['text' => 'Sejarah kereta api'] && $r['generationConfig']['responseJsonSchema']['properties']['kind']['enum'] === ['timeline']);
    }

    public function test_a_diagram_needs_a_request_or_pages(): void
    {
        Http::fake();
        $this->draw(['prompt' => 'x'])->assertUnauthorized();
        $this->as($this->user());
        $this->draw([])->assertUnprocessable();
        $this->draw(['prompt' => str_repeat('x', 2001)])->assertUnprocessable();
        $this->draw(['prompt' => 'x', 'kind' => 'lingkaran'])->assertUnprocessable();
        $this->draw(['pages' => array_fill(0, 11, ['text' => 'x'])])->assertUnprocessable();
        Http::assertNothingSent();
    }

    /** @param array<string, mixed> $data */
    private function askAi(string $what, array $data): TestResponse
    {
        return $this->post("/api/v1/ai/{$what}", $data + ['language' => 'id'], ['Accept' => 'application/json']);
    }

    public function test_a_question_is_answered_from_the_pages_with_where_it_came_from(): void
    {
        Http::fake(['*' => Http::response($this->gemini(['found' => true, 'answer' => ' Rapatnya hari Selasa. ', 'pages' => [2, 2, 7, 0, 'x', 1]]))]);
        $this->as($this->user());

        $this->askAi('ask', ['question' => 'Kapan rapatnya?', 'pages' => [['text' => 'satu'], ['text' => 'rapat Selasa']]])->assertOk()
            ->assertExactJson(['found' => true, 'answer' => 'Rapatnya hari Selasa.', 'pages' => [1, 0], 'by' => 'Google Gemini', 'left' => 29]);

        Http::assertSent(fn (Request $r) => str_contains($r['contents'][0]['parts'][4]['text'], 'Kapan rapatnya?')
            && str_contains($r['system_instruction']['parts'][0]['text'], 'answer in Indonesian'));
    }

    public function test_an_answer_that_is_not_in_the_notes_is_never_passed_on(): void
    {
        Http::fake(['*' => Http::response($this->gemini(['found' => false, 'answer' => 'Mungkin hari Rabu.', 'pages' => [1]]))]);
        $this->as($this->user());

        $this->askAi('ask', ['question' => 'Kapan?', 'pages' => [['text' => 'satu']]])->assertOk()
            ->assertJsonPath('found', false)->assertJsonPath('answer', '')->assertJsonPath('pages', []);
    }

    public function test_search_words_come_from_the_question_alone(): void
    {
        Http::fake(['*' => Http::response($this->gemini(['terms' => ['kata depan', ' preposition ', '', 'kata depan', ['x'], "object\nof"]]))]);
        $this->as($this->user());

        $this->askAi('terms', ['question' => 'Apa itu preposisi?'])->assertOk()->assertJsonPath('terms', ['kata depan', 'preposition', 'object of']);
        $this->askAi('terms', ['question' => 'Apa?', 'pages' => [['text' => 'isi']]])->assertUnprocessable();
        Http::assertSentCount(1);
    }

    public function test_writing_is_translated_into_the_chosen_language(): void
    {
        Http::fake(['*' => Http::response($this->gemini(['source' => 'The cat sat.', 'translation' => 'Kucing itu duduk.']))]);
        $this->as($this->user());

        $this->askAi('translate', ['to' => 'id', 'pages' => [['image' => UploadedFile::fake()->image('a.jpg', 40, 60)]]])->assertOk()
            ->assertExactJson(['source' => 'The cat sat.', 'translation' => 'Kucing itu duduk.', 'by' => 'Google Gemini', 'left' => 29]);
        Http::assertSent(fn (Request $r) => str_contains(json_encode($r->data()), 'into Indonesian'));
    }

    public function test_incomplete_questions_and_translations_never_reach_google(): void
    {
        Http::fake();
        $this->as($this->user());
        $page = [['text' => 'x']];
        $this->askAi('ask', ['pages' => $page])->assertUnprocessable();
        $this->askAi('ask', ['question' => 'Apa?'])->assertUnprocessable();
        $this->askAi('ask', ['question' => str_repeat('x', 501), 'pages' => $page])->assertUnprocessable();
        $this->askAi('translate', ['to' => 'xx', 'pages' => $page])->assertUnprocessable();
        $this->askAi('translate', ['to' => 'en', 'pages' => [...$page, ...$page]])->assertUnprocessable();
        Http::assertNothingSent();
    }

    public function test_the_app_is_told_what_this_server_can_do(): void
    {
        $this->getJson('/api/v1/config')->assertOk()->assertJsonPath('ai.ask', true)->assertJsonPath('ai.translate.0', 'id');
    }

    public function test_bad_requests_never_reach_google(): void
    {
        Http::fake();
        $this->send('summary')->assertUnauthorized();

        $this->as($this->user());
        $this->send('summary', [])->assertUnprocessable();
        $this->send('summary', [['text' => '']])->assertUnprocessable();
        $this->send('summary', array_fill(0, 11, ['text' => 'x']))->assertUnprocessable();
        // A real file: fakes report the type that belongs to their name.
        $path = tempnam(sys_get_temp_dir(), 'ai');
        file_put_contents($path, 'bukan gambar');
        $this->send('summary', [['image' => new UploadedFile($path, 'x.jpg', 'image/jpeg', null, true)]])->assertUnprocessable();
        unlink($path);
        $this->travel(2)->minutes();
        $this->send('summary', [['text' => 'x']], 'fr')->assertUnprocessable();

        $this->aiKeys();
        $this->send('summary')->assertStatus(503)->assertJsonPath('code', 'ai_off');
        Http::assertNothingSent();
    }
}
