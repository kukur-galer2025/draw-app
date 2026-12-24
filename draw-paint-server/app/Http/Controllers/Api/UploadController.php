<?php

namespace App\Http\Controllers\Api;

use App\Collab\Activity;
use App\Collab\AssetStore;
use App\Collab\Realtime;
use App\Http\Controllers\Controller;
use App\Http\Resources\AssetResource;
use App\Models\Notebook;
use App\Models\Upload;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Cache;
use Illuminate\Support\Facades\Gate;
use Illuminate\Support\Facades\Storage;
use Illuminate\Validation\Rule;

/**
 * Resumable chunked upload for big files such as long lecture recordings:
 *   1. POST   /uploads                    -> id, chunk_size, chunk_count
 *   2. PUT    /uploads/{id}/chunks/{n}     raw bytes (any order, retry-safe)
 *   3. GET    /uploads/{id}                -> which chunks arrived (to resume)
 *   4. POST   /uploads/{id}/complete       -> asset (SHA-256 verified)
 */
class UploadController extends Controller
{
    public function __construct(private AssetStore $store) {}

    public function store(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'kind' => ['required', Rule::in(AssetStore::kinds())],
            'mime' => ['required', 'string', 'max:100'],
            'filename' => ['sometimes', 'nullable', 'string', 'max:200'],
            'size' => ['required', 'integer', 'min:1', 'max:'.(config('collab.assets.max_mb') * 1024 * 1024)],
            'sha256' => ['required', 'string', 'size:64', 'regex:/^[0-9a-fA-F]+$/'],
            'chunk_size' => ['sometimes', 'integer', 'min:'.config('collab.assets.chunk_min_bytes'), 'max:'.config('collab.assets.chunk_max_bytes')],
            'meta' => ['sometimes', 'nullable', 'array'],
        ]);
        $this->store->checkType($data['kind'], $data['mime'], 'mime');
        $sha = strtolower($data['sha256']);

        // Instant upload: the notebook already has these exact bytes.
        if ($asset = $this->store->find($notebook, $sha)) {
            return response()->json(['complete' => true, 'asset' => (new AssetResource($asset))->toArray($request)]);
        }

        $chunkSize = min($data['chunk_size'] ?? 4 * 1024 * 1024, max($data['size'], config('collab.assets.chunk_min_bytes')));
        $upload = $notebook->uploads()->create([
            'user_id' => $request->user()->id,
            'kind' => $data['kind'],
            'mime' => $data['mime'],
            'filename' => $data['filename'] ?? null,
            'size' => $data['size'],
            'sha256' => $sha,
            'chunk_size' => $chunkSize,
            'chunk_count' => (int) ceil($data['size'] / $chunkSize),
            'meta' => $data['meta'] ?? null,
        ]);

        return response()->json($this->status($upload), 201);
    }

    public function show(Request $request, Notebook $notebook, Upload $upload): JsonResponse
    {
        $this->authorizeUpload($request, $notebook, $upload);

        return response()->json($this->status($upload));
    }

    public function chunk(Request $request, Notebook $notebook, Upload $upload, int $index): JsonResponse
    {
        $this->authorizeUpload($request, $notebook, $upload);
        abort_if($upload->completed_at !== null, 409, 'Upload sudah selesai.');
        abort_if($index < 0 || $index >= $upload->chunk_count, 422, 'Nomor potongan di luar jangkauan.');

        $body = $request->getContent();
        $expected = $upload->expectedChunkSize($index);
        abort_if(strlen($body) !== $expected, 422, "Ukuran potongan {$index} harus {$expected} byte, diterima ".strlen($body).'.');
        $checksum = $request->header('X-Chunk-SHA256');
        abort_if($checksum && strtolower($checksum) !== hash('sha256', $body), 422, 'Checksum potongan tidak cocok.');

        Storage::disk(config('collab.assets.disk'))->put($upload->chunkPath($index), $body);

        return response()->json(['index' => $index, 'received' => strlen($body)]);
    }

    public function complete(Request $request, Notebook $notebook, Upload $upload): JsonResponse
    {
        $this->authorizeUpload($request, $notebook, $upload);

        // One completion at a time per upload (double taps, retries).
        $lock = Cache::lock('upload-complete:'.$upload->id, 300);
        abort_unless($lock->get(), 409, 'Upload sedang diproses.');

        try {
            $upload->refresh();
            if ($upload->completed_at && $upload->asset_id) {
                $asset = $notebook->assets()->findOrFail($upload->asset_id);

                return response()->json(['complete' => true, 'asset' => (new AssetResource($asset))->toArray($request)]);
            }

            $missing = array_values(array_diff(range(0, $upload->chunk_count - 1), $this->received($upload)));
            abort_if($missing, 422, 'Masih ada potongan yang belum terkirim: '.implode(',', array_slice($missing, 0, 20)));

            $disk = Storage::disk(config('collab.assets.disk'));
            $joined = fopen('php://temp/maxmemory:'.(8 * 1024 * 1024), 'w+b');
            $hash = hash_init('sha256');
            for ($i = 0; $i < $upload->chunk_count; $i++) {
                $part = $disk->readStream($upload->chunkPath($i));
                while (! feof($part)) {
                    $buf = fread($part, 1024 * 1024);
                    hash_update($hash, $buf);
                    fwrite($joined, $buf);
                }
                fclose($part);
            }
            $sha = hash_final($hash);
            if ($sha !== $upload->sha256) {
                fclose($joined);
                $disk->deleteDirectory($upload->chunkDir());
                $upload->delete();
                abort(422, 'Checksum file tidak cocok. Mulai upload dari awal.');
            }
            rewind($joined);

            [$asset, $created] = $this->store->store(
                $notebook, $request->user(), $upload->kind, $upload->mime, $sha, $upload->size,
                $joined, $upload->filename, $upload->meta,
            );
            $upload->forceFill(['completed_at' => now(), 'asset_id' => $asset->id])->save();
            $disk->deleteDirectory($upload->chunkDir());
        } finally {
            $lock->release();
        }

        if ($created) {
            Activity::log($notebook, $request->user(), 'asset.added', ['asset_id' => $asset->id, 'kind' => $asset->kind]);
            Realtime::notebook($notebook, 'asset.added', ['asset_id' => $asset->id, 'kind' => $asset->kind], $request->user());
        }

        return response()->json(['complete' => true, 'asset' => (new AssetResource($asset))->toArray($request)], $created ? 201 : 200);
    }

    public function destroy(Request $request, Notebook $notebook, Upload $upload): JsonResponse
    {
        $this->authorizeUpload($request, $notebook, $upload);
        Storage::disk(config('collab.assets.disk'))->deleteDirectory($upload->chunkDir());
        $upload->delete();

        return response()->json(['message' => 'Upload dibatalkan.']);
    }

    private function authorizeUpload(Request $request, Notebook $notebook, Upload $upload): void
    {
        Gate::authorize('edit', $notebook);
        abort_unless($upload->user_id === $request->user()->id, 404);
    }

    private function received(Upload $upload): array
    {
        $disk = Storage::disk(config('collab.assets.disk'));

        return collect($disk->files($upload->chunkDir()))
            ->map(fn ($f) => (int) basename($f))
            ->filter(fn ($i) => $disk->size($upload->chunkPath($i)) === $upload->expectedChunkSize($i))
            ->sort()->values()->all();
    }

    private function status(Upload $upload): array
    {
        return [
            'id' => $upload->id,
            'complete' => $upload->completed_at !== null,
            'asset_id' => $upload->asset_id,
            'size' => $upload->size,
            'chunk_size' => $upload->chunk_size,
            'chunk_count' => $upload->chunk_count,
            'received' => $this->received($upload),
        ];
    }
}
