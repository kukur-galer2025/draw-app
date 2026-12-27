<?php

namespace Tests\Feature;

use App\Models\Story;
use Illuminate\Support\Facades\DB;
use Illuminate\Testing\TestResponse;
use Tests\TestCase;

class StoryTest extends TestCase
{
    private const SCRIPT = '{"v":1,"pages":[{"w":10,"h":10,"strokes":[]}]}';

    private const PICTURE = "RIFF\x10\x00\x00\x00WEBPVP8 gambar";

    private const VOICE = "\x00\x00\x00\x18ftypmp42suara yang direkam";

    /** @return array<string, string> */
    private function files(bool $voice = true): array
    {
        return ['cerita' => self::SCRIPT, '0-awal' => self::PICTURE, '0-akhir' => self::PICTURE] + ($voice ? ['suara' => self::VOICE] : []);
    }

    private function start(array $files, array $with = []): TestResponse
    {
        return $this->postJson('/api/v1/stories', $with + [
            'title' => 'Belajar gitar', 'days' => 7, 'pages' => 1, 'length_ms' => 26000, 'voice' => isset($files['suara']), 'files' => array_map(strlen(...), $files),
        ]);
    }

    private function send(string $id, string $file, string $bytes, int $offset = 0): TestResponse
    {
        return $this->call('PUT', "/api/v1/stories/{$id}/files/{$file}?offset={$offset}", server: ['CONTENT_TYPE' => 'application/octet-stream', 'HTTP_ACCEPT' => 'application/json'], content: $bytes);
    }

    /** @return array{id: string, url: string, path: string} */
    private function publish(?array $files = null, array $with = []): array
    {
        $files ??= $this->files();
        $id = $this->start($files, $with)->assertCreated()->json('id');
        foreach ($files as $name => $bytes) {
            $this->send($id, $name, $bytes)->assertOk();
        }
        $url = $this->postJson("/api/v1/stories/{$id}/publish")->assertOk()->json('data.url');

        return ['id' => $id, 'url' => $url, 'path' => parse_url($url, PHP_URL_PATH)];
    }

    public function test_a_story_is_sent_in_pieces_and_opens_for_anyone_with_the_link(): void
    {
        $this->as($this->user(['name' => 'Rara']));
        $files = $this->files();
        $id = $this->start($files)->assertCreated()->json('id');

        $this->send($id, 'suara', substr(self::VOICE, 0, 9))->assertOk()->assertJson(['received' => 9]);
        // The same piece again after a lost answer is ignored; a gap or too much is refused.
        $this->send($id, 'suara', substr(self::VOICE, 0, 9))->assertOk()->assertJson(['received' => 9]);
        $this->send($id, 'suara', 'x', 20)->assertUnprocessable();
        $this->send($id, 'suara', self::VOICE, 9)->assertUnprocessable();
        $this->send($id, 'suara', substr(self::VOICE, 9), 9)->assertOk()->assertJson(['received' => strlen(self::VOICE)]);
        $this->send($id, '1-awal', self::PICTURE)->assertNotFound();
        $this->postJson("/api/v1/stories/{$id}/publish")->assertUnprocessable();
        foreach (['cerita', '0-awal', '0-akhir'] as $name) {
            $this->send($id, $name, $files[$name])->assertOk();
        }
        $url = $this->postJson("/api/v1/stories/{$id}/publish")->assertOk()
            ->assertJsonPath('data.title', 'Belajar gitar')->assertJsonPath('data.voice', true)->json('data.url');

        $this->app['auth']->forgetGuards();
        $path = parse_url($url, PHP_URL_PATH);
        $this->get($path)->assertOk()->assertSee('Belajar gitar')->assertSee('Rara')->assertSee('noindex')->assertHeader('Referrer-Policy', 'no-referrer');
        $this->get("{$path}/cerita")->assertOk()->assertHeader('Content-Type', 'application/json')->assertHeader('X-Content-Type-Options', 'nosniff');
        $this->get("{$path}/0-akhir")->assertOk()->assertHeader('Content-Type', 'image/webp');
        $this->assertSame(self::VOICE, $this->get("{$path}/suara")->assertOk()->assertHeader('Content-Type', 'audio/mp4')->streamedContent());
        // Browsers ask for the voice in parts to jump through it.
        $this->assertSame('ftyp', $this->get("{$path}/suara", ['Range' => 'bytes=4-7'])->assertStatus(206)->streamedContent());
        $this->get("{$path}/1-akhir")->assertNotFound();
    }

    public function test_the_link_shows_no_email_and_is_not_readable_in_the_database(): void
    {
        $this->as($this->user(['email' => 'rahasia@contoh.test']));
        $story = $this->publish();
        $token = basename($story['path']);

        $this->get($story['path'])->assertOk()->assertDontSee('rahasia@contoh.test');
        $this->assertStringNotContainsString($token, json_encode(DB::table('stories')->first()));
    }

    public function test_broken_or_foreign_files_are_never_published(): void
    {
        $this->as($this->user());
        $broken = [
            ['cerita' => '<script>alert(1)</script>'],
            ['cerita' => '{"pages":['],
            ['0-awal' => '<html>bukan gambar</html>'],
            ['suara' => '<html>bukan suara</html>'],
        ];
        foreach ($broken as $wrong) {
            $files = array_merge($this->files(), $wrong);
            $id = $this->start($files)->assertCreated()->json('id');
            foreach ($files as $name => $bytes) {
                $this->send($id, $name, $bytes)->assertOk();
            }
            $this->postJson("/api/v1/stories/{$id}/publish")->assertUnprocessable();
        }
        $this->getJson('/api/v1/stories')->assertOk()->assertJsonCount(0, 'data');
    }

    public function test_limits_are_checked_before_anything_is_sent(): void
    {
        config(['collab.stories.per_user' => 1]);
        $this->as($this->user());
        $files = $this->files(false);
        $this->start($files, ['days' => 31])->assertUnprocessable();
        $this->start($files, ['pages' => 21])->assertUnprocessable();
        $this->start($files, ['pages' => 2])->assertUnprocessable();
        $this->start($files, ['voice' => true])->assertUnprocessable();
        $this->start($files, ['files' => ['cerita' => 10, '0-awal' => 10, '0-akhir' => 200 * 1024 * 1024]])->assertUnprocessable();
        $this->start($files, ['files' => ['cerita' => 10, '0-awal' => 10, '../0-akhir' => 10]])->assertUnprocessable();
        $this->publish($files);
        $this->start($files)->assertUnprocessable()->assertJsonFragment(['message' => 'Sudah ada 1 link yang aktif. Cabut yang tidak dipakai lagi dulu.']);
    }

    public function test_only_the_owner_sees_and_revokes_a_link(): void
    {
        $owner = $this->user();
        $this->as($owner);
        $story = $this->publish();

        $this->as($this->user());
        $this->getJson('/api/v1/stories')->assertOk()->assertJsonCount(0, 'data');
        $this->deleteJson("/api/v1/stories/{$story['id']}")->assertNotFound();
        $this->send($story['id'], 'cerita', 'x')->assertNotFound();

        $this->as($owner);
        // Published files cannot be swapped any more.
        $this->send($story['id'], 'cerita', 'x')->assertNotFound();
        $this->getJson('/api/v1/stories')->assertOk()->assertJsonPath('data.0.url', $story['url']);
        $this->deleteJson("/api/v1/stories/{$story['id']}")->assertOk();
        $this->get($story['path'])->assertNotFound()->assertSee('tidak tersedia');
        $this->get("{$story['path']}/suara")->assertNotFound();
        Story::disk()->assertMissing("stories/{$story['id']}/suara");
    }

    public function test_expired_and_abandoned_stories_are_removed_with_their_files(): void
    {
        $this->as($this->user());
        $old = $this->publish(with: ['days' => 1]);
        $kept = $this->publish(with: ['days' => 7]);
        $half = $this->start($this->files())->assertCreated()->json('id');
        $this->send($half, 'suara', self::VOICE)->assertOk();

        $this->travel(2)->days();
        $this->get($old['path'])->assertNotFound();
        $this->artisan('collab:prune')->assertSuccessful();

        $this->assertSame([$kept['id']], Story::pluck('id')->all());
        Story::disk()->assertMissing(["stories/{$old['id']}/suara", "stories/{$half}/suara"]);
        $this->get($kept['path'])->assertOk();
    }

    public function test_deleting_the_account_removes_its_stories(): void
    {
        $user = $this->user(['password' => bcrypt('kata-sandi-lama')]);
        $token = $user->createToken('tes')->plainTextToken;
        $this->as($user);
        $story = $this->publish();
        $this->app['auth']->forgetGuards();

        $this->withToken($token)->deleteJson('/api/v1/me', ['password' => 'kata-sandi-lama'])->assertOk();
        $this->assertSame(0, Story::count());
        Story::disk()->assertMissing("stories/{$story['id']}/suara");
    }
}
