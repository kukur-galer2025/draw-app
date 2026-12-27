<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\Story;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Cache;
use Illuminate\Support\Str;

/**
 * Pages that tell a story, shared by link:
 *   1. POST /stories {title, days, pages, length_ms, voice, files: {name: size}}  -> id
 *   2. PUT  /stories/{id}/files/{name}?offset=N   raw bytes in order, for every file
 *   3. POST /stories/{id}/publish                 -> the public link
 * GET /stories lists the links that still work, DELETE /stories/{id} revokes one.
 */
class StoryController extends Controller
{
    public function index(Request $request): JsonResponse
    {
        $stories = Story::query()->open()->where('user_id', $request->user()->id)->latest('published_at')->get();

        return response()->json(['data' => $stories->map(fn (Story $s) => $this->summary($s))]);
    }

    public function store(Request $request): JsonResponse
    {
        $limits = config('collab.stories');
        $data = $request->validate([
            'title' => ['required', 'string', 'max:120'],
            'days' => ['required', 'integer', 'min:1', 'max:'.$limits['max_days']],
            'pages' => ['required', 'integer', 'min:1', 'max:'.$limits['max_pages']],
            'length_ms' => ['required', 'integer', 'min:1', 'max:'.(24 * 3600 * 1000)],
            'voice' => ['required', 'boolean'],
            'files' => ['required', 'array'],
            'files.*' => ['required', 'integer', 'min:1'],
        ], ['pages.max' => 'Terlalu banyak halaman. Maksimal '.$limits['max_pages'].' halaman per link.']);

        $names = Story::fileNames($data['pages'], (bool) $data['voice']);
        abort_if(array_diff($names, array_keys($data['files'])) !== [] || count($data['files']) !== count($names), 422, 'Daftar file tidak lengkap.');
        abort_if($data['files']['cerita'] > $limits['max_script_mb'] * 1024 * 1024, 422, 'Tulisannya terlalu banyak untuk satu link. Pilih lebih sedikit halaman.');
        abort_if(array_sum($data['files']) > $limits['max_mb'] * 1024 * 1024, 422, 'Ukurannya terlalu besar. Maksimal '.$limits['max_mb'].' MB per link.');

        $mine = Story::where('user_id', $request->user()->id);
        // Uploads that stopped halfway must not block the next try.
        (clone $mine)->whereNull('published_at')->where('updated_at', '<', now()->subMinutes(10))->get()->each->delete();
        abort_if((clone $mine)->where('expires_at', '>', now())->count() >= $limits['per_user'], 422,
            'Sudah ada '.$limits['per_user'].' link yang aktif. Cabut yang tidak dipakai lagi dulu.');

        $token = Str::random(32);
        $story = Story::create([
            'user_id' => $request->user()->id,
            'title' => $data['title'],
            'token' => $token,
            'token_hash' => hash('sha256', $token),
            'files' => array_map(intval(...), $data['files']),
            'pages' => $data['pages'],
            'length_ms' => $data['length_ms'],
            'voice' => $data['voice'],
            'expires_at' => now()->addDays((int) $data['days']),
        ]);

        return response()->json(['id' => $story->id], 201);
    }

    public function content(Request $request, Story $story, string $file): JsonResponse
    {
        $this->authorizeOwner($request, $story);
        $size = $story->files[$file] ?? null;
        abort_if($size === null || $story->published_at !== null, 404);
        $lock = Cache::lock('story:'.$story->id.':'.$file, 60);
        abort_unless($lock->get(), 409, 'Potongan sebelumnya masih diproses.');
        try {
            $received = $story->received($file);
            $offset = $request->integer('offset');
            // Anything before $received is a repeated piece whose first answer got lost.
            if ($offset >= $received) {
                $body = $request->getContent();
                abort_if($offset !== $received || $received + strlen($body) > $size, 422, 'Potongan file tidak cocok. Mulai dari awal.');
                abort_if($body === '' || strlen($body) > config('collab.assets.chunk_max_bytes'), 422, 'Ukuran potongan tidak valid.');
                Story::disk()->makeDirectory($story->folder());
                file_put_contents(Story::disk()->path($story->filePath($file)), $body, FILE_APPEND);
                $received += strlen($body);
                $story->touch();
            }
        } finally {
            $lock->release();
        }

        return response()->json(['received' => $received, 'size' => $size]);
    }

    public function publish(Request $request, Story $story): JsonResponse
    {
        $this->authorizeOwner($request, $story);
        if ($story->published_at === null) {
            foreach ($story->files as $name => $size) {
                abort_if($story->received($name) !== $size, 422, 'Masih ada file yang belum terkirim.');
                abort_unless($this->looksRight($story, $name), 422, 'Ada file yang rusak. Buat link-nya lagi.');
            }
            $story->update(['published_at' => now()]);
        }

        return response()->json(['data' => $this->summary($story)]);
    }

    public function destroy(Request $request, Story $story): JsonResponse
    {
        $this->authorizeOwner($request, $story);
        $story->delete();

        return response()->json(['message' => 'Link dicabut dan isinya dihapus dari server.']);
    }

    private function authorizeOwner(Request $request, Story $story): void
    {
        abort_unless($story->user_id === $request->user()->id, 404);
    }

    /** These files are handed to strangers, so nothing but the announced kinds may pass. */
    private function looksRight(Story $story, string $name): bool
    {
        $path = Story::disk()->path($story->filePath($name));
        if ($name === 'cerita') {
            $script = (string) file_get_contents($path);

            // Checked without decoding: a long lecture is millions of numbers.
            return str_starts_with($script, '{') && json_validate($script);
        }
        $head = (string) file_get_contents($path, length: 12);

        return $name === 'suara' ? substr($head, 4, 4) === 'ftyp' : str_starts_with($head, 'RIFF') && substr($head, 8, 4) === 'WEBP';
    }

    private function summary(Story $s): array
    {
        return [
            'id' => $s->id,
            'title' => $s->title,
            'url' => $s->url(),
            'pages' => $s->pages,
            'length_ms' => $s->length_ms,
            'voice' => $s->voice,
            'created_at' => $s->published_at?->toIso8601String(),
            'expires_at' => $s->expires_at->toIso8601String(),
        ];
    }
}
