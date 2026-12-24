<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Notebook;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Gate;
use Illuminate\Support\Str;

/**
 * Search a notebook for the web viewer: page text the app sent with each preview
 * (imported PDF text and recognised handwriting) and recording transcripts.
 * Matching ignores case, accents and repeated spaces.
 */
class SearchController extends Controller
{
    public const MAX_RESULTS = 200;

    public function __invoke(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $data = $request->validate(['q' => ['required', 'string', 'min:2', 'max:80']]);
        $query = self::normalize($data['q']);
        abort_if(mb_strlen($query) < 2, 422, 'Kata yang dicari terlalu pendek.');

        /** @var list<array<string, mixed>> $hits */
        $hits = [];
        $pages = $notebook->pages()->whereNotNull('text')->orderBy('position')->get(['id', 'position', 'text']);
        foreach ($pages as $page) {
            foreach ($page->text ?? [] as $line) {
                if (! is_array($line) || ! str_contains(self::normalize((string) ($line['t'] ?? '')), $query)) {
                    continue;
                }
                $hits[] = ['type' => 'page', 'page_id' => $page->id, 'position' => (int) $page->position,
                    'text' => (string) $line['t'], 'bounds' => $line['b'] ?? null];
                if (count($hits) >= self::MAX_RESULTS) {
                    break 2;
                }
            }
        }

        $recordings = $notebook->recordings()->whereNotNull('transcript')->orderBy('started_at')->get(['id', 'title', 'transcript']);
        foreach ($recordings as $recording) {
            if (count($hits) >= self::MAX_RESULTS) {
                break;
            }
            foreach ($recording->transcript['segments'] ?? [] as $segment) {
                if (! is_array($segment) || ! str_contains(self::normalize((string) ($segment['text'] ?? '')), $query)) {
                    continue;
                }
                $hits[] = ['type' => 'transcript', 'recording_id' => $recording->id, 'title' => $recording->title,
                    'start_ms' => (int) ($segment['start_ms'] ?? 0), 'text' => (string) $segment['text']];
                if (count($hits) >= self::MAX_RESULTS) {
                    break;
                }
            }
        }

        return response()->json(['data' => $hits, 'truncated' => count($hits) >= self::MAX_RESULTS]);
    }

    /** Lowercase, strip accents and collapse whitespace, the same way on both sides of the match. */
    public static function normalize(string $text): string
    {
        return trim((string) preg_replace('/\s+/u', ' ', Str::lower(Str::ascii($text))));
    }
}
