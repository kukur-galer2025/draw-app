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
 * Summaries and flashcards from pages the app sends along (multipart: pages[i][image], pages[i][text], language).
 * Works for notebooks that are not in the cloud too, and keeps nothing.
 */
class AiController extends Controller
{
    private const MAX_IMAGE_KB = 2048;

    private const MAX_TEXT = 20000;

    public function __construct(private readonly NoteAi $ai) {}

    public function summary(Request $request): JsonResponse
    {
        return $this->answer($request, fn (array $pages, string $language) => $this->ai->summary($pages, $language));
    }

    public function cards(Request $request): JsonResponse
    {
        return $this->answer($request, fn (array $pages, string $language) => $this->ai->cards($pages, $language));
    }

    /** @param  \Closure(list<array{text: string, image: ?string, mime: ?string}>, string): array<string, mixed>  $ask */
    private function answer(Request $request, \Closure $ask): JsonResponse
    {
        if (NoteAi::offer() === null) {
            return $this->refuse('off', 'Fitur AI belum aktif di server ini.', 503);
        }
        $data = $request->validate([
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
        ], array_values($data['pages']));

        try {
            $answer = $ask($pages, $data['language']);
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
