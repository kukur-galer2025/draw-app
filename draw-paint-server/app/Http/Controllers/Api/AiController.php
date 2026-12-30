<?php

namespace App\Http\Controllers\Api;

use App\Collab\AiFailed;
use App\Collab\NoteAi;
use App\Http\Controllers\Controller;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Validation\Rule;

/**
 * Summaries, flashcards, diagrams, answers and translations from pages the app sends along (multipart: pages[i][image],
 * pages[i][text], language); a diagram can also come from a typed prompt. Works for notebooks that are not in the cloud
 * too, and keeps nothing.
 */
class AiController extends Controller
{
    private const MAX_IMAGE_KB = 2048;

    private const MAX_TEXT = 20000;

    private const MAX_PROMPT = 2000;

    private const MAX_QUESTION = 500;

    public function __construct(private readonly NoteAi $ai) {}

    public function summary(Request $request): JsonResponse
    {
        return $this->answer($request, fn (array $pages, string $language) => $this->ai->summary($pages, $language));
    }

    public function cards(Request $request): JsonResponse
    {
        return $this->answer($request, fn (array $pages, string $language) => $this->ai->cards($pages, $language));
    }

    public function diagram(Request $request): JsonResponse
    {
        return $this->answer(
            $request,
            fn (array $pages, string $language, array $data) => $this->ai->diagram($pages, trim((string) ($data['prompt'] ?? '')), $data['kind'], $language),
            [
                'prompt' => ['nullable', 'required_without:pages', 'string', 'max:'.self::MAX_PROMPT],
                'kind' => ['required', Rule::in(['auto', 'flow', 'mind', 'timeline'])],
                'pages' => ['sometimes', 'array', 'min:1', 'max:'.config('collab.ai.max_pages')],
            ],
        );
    }

    /** A question about the pages the app found and showed to the person. */
    public function ask(Request $request): JsonResponse
    {
        return $this->answer(
            $request,
            fn (array $pages, string $language, array $data) => $this->ai->answer($pages, trim($data['question']), $language),
            ['question' => ['required', 'string', 'max:'.self::MAX_QUESTION]],
        );
    }

    /** Search words for a question, when the app found no page with its own words. */
    public function terms(Request $request): JsonResponse
    {
        return $this->answer(
            $request,
            fn (array $pages, string $language, array $data) => $this->ai->terms(trim($data['question']), $language),
            ['question' => ['required', 'string', 'max:'.self::MAX_QUESTION], 'pages' => ['prohibited']],
        );
    }

    public function translate(Request $request): JsonResponse
    {
        return $this->answer(
            $request,
            fn (array $pages, string $language, array $data) => $this->ai->translate($pages[0], $data['to']),
            ['to' => ['required', Rule::in(array_keys(NoteAi::LANGUAGES))], 'pages' => ['required', 'array', 'size:1']],
        );
    }

    /**
     * @param  \Closure(list<array{text: string, image: ?string, mime: ?string}>, string, array<string, mixed>): array<string, mixed>  $ask
     * @param  array<string, list<mixed>>  $rules  what this task needs besides, or instead of, the pages
     */
    private function answer(Request $request, \Closure $ask, array $rules = []): JsonResponse
    {
        if (NoteAi::offer() === null) {
            return $this->refuse('off', 'Fitur AI belum aktif di server ini.', 503);
        }
        $data = $request->validate($rules + [
            'language' => ['required', Rule::in(['id', 'en'])],
            'pages' => ['required', 'array', 'min:1', 'max:'.config('collab.ai.max_pages')],
            'pages.*.text' => ['nullable', 'string', 'max:'.self::MAX_TEXT],
            'pages.*.image' => ['required_without:pages.*.text', 'file', 'mimetypes:image/jpeg,image/png,image/webp', 'max:'.self::MAX_IMAGE_KB],
        ]);

        // One person must not use up the quota that everyone on this server shares.
        $key = 'ai:'.$request->user()->id.':'.now()->toDateString();
        $daily = config('collab.ai.daily_per_user');
        if (RateLimiter::tooManyAttempts($key, $daily)) {
            return $this->refuse('daily', 'Jatah AI-mu untuk hari ini sudah habis. Coba lagi besok.', 429);
        }
        $pages = array_map(fn (array $page) => [
            'text' => (string) ($page['text'] ?? ''),
            'image' => isset($page['image']) ? $page['image']->getContent() : null,
            'mime' => isset($page['image']) ? $page['image']->getMimeType() : null,
        ], array_values($data['pages'] ?? []));

        try {
            $answer = $ask($pages, $data['language'], $data);
        } catch (AiFailed $e) {
            // Refused or broken answers use up the shared quota as well.
            if (in_array($e->reason, ['blocked', 'incomplete'], true)) {
                RateLimiter::hit($key, 86400);
            }

            return $this->refuse($e->reason, $e->getMessage(), $e->status);
        }
        RateLimiter::hit($key, 86400);

        return response()->json($answer + ['left' => RateLimiter::remaining($key, $daily)]);
    }

    private function refuse(string $reason, string $message, int $status): JsonResponse
    {
        return response()->json(['message' => $message, 'code' => 'ai_'.$reason], $status);
    }
}
