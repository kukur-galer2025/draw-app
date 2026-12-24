<?php

namespace App\Http\Controllers\Api;

use App\Collab\Activity;
use App\Collab\AssetStore;
use App\Collab\AssetUsage;
use App\Collab\Realtime;
use App\Http\Controllers\Controller;
use App\Http\Resources\AssetResource;
use App\Models\Asset;
use App\Models\Notebook;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;
use Illuminate\Support\Facades\Storage;
use Illuminate\Validation\Rule;
use Symfony\Component\HttpFoundation\Response;

class AssetController extends Controller
{
    public function __construct(private AssetStore $store) {}

    public function index(Request $request, Notebook $notebook): AnonymousResourceCollection
    {
        Gate::authorize('view', $notebook);
        $request->validate(['kind' => ['sometimes', Rule::in(AssetStore::kinds())]]);

        return AssetResource::collection(
            $notebook->assets()
                ->when($request->filled('kind'), fn ($q) => $q->where('kind', $request->input('kind')))
                ->latest()->cursorPaginate(100)
        );
    }

    /** Single-request upload (multipart field "file"). Bigger files: use /uploads. */
    public function store(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'file' => ['required', 'file', 'max:'.config('collab.assets.direct_max_kb')],
            'kind' => ['required', Rule::in(AssetStore::kinds())],
            'meta' => ['sometimes', 'nullable', 'array'],
            'sha256' => ['sometimes', 'string', 'size:64'],
        ]);

        $file = $request->file('file');
        $mime = $this->store->sniff($file->getRealPath());
        $this->store->checkType($data['kind'], $mime);
        $sha = hash_file('sha256', $file->getRealPath());
        abort_if(isset($data['sha256']) && strtolower($data['sha256']) !== $sha, 422, 'Checksum file tidak cocok. Upload ulang.');

        [$asset, $created] = $this->store->store(
            $notebook, $request->user(), $data['kind'], $mime, $sha,
            (int) $file->getSize(), $file->getRealPath(), $file->getClientOriginalName(), $data['meta'] ?? null,
        );

        if ($created) {
            Activity::log($notebook, $request->user(), 'asset.added', ['asset_id' => $asset->id, 'kind' => $asset->kind]);
            Realtime::notebook($notebook, 'asset.added', ['asset_id' => $asset->id, 'kind' => $asset->kind], $request->user());
        }

        return (new AssetResource($asset))->response()->setStatusCode($created ? 201 : 200);
    }

    public function show(Request $request, Notebook $notebook, Asset $asset): AssetResource
    {
        Gate::authorize('view', $notebook);

        return new AssetResource($asset);
    }

    /**
     * Streams the bytes (with HTTP Range, so audio can seek) or, on cloud
     * disks, redirects to a short-lived signed URL.
     */
    public function download(Request $request, Notebook $notebook, Asset $asset): Response
    {
        Gate::authorize('view', $notebook);
        $disk = Storage::disk($asset->disk);
        $etag = '"'.$asset->sha256.'"';

        if ($request->header('If-None-Match') === $etag) {
            return response('', 304, ['ETag' => $etag]);
        }

        if (! in_array(config("filesystems.disks.{$asset->disk}.driver"), ['local'], true)) {
            return redirect()->away($disk->temporaryUrl($asset->path, now()->addMinutes(config('collab.assets.url_minutes'))));
        }

        abort_unless($disk->exists($asset->path), 404, 'File aset hilang dari penyimpanan.');

        return response()->file($disk->path($asset->path), [
            'Content-Type' => $asset->mime,
            'ETag' => $etag,
            'Cache-Control' => 'private, max-age=31536000, immutable',
            'Accept-Ranges' => 'bytes',
        ]);
    }

    public function destroy(Request $request, Notebook $notebook, Asset $asset): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $role = $notebook->roleOf($request->user());
        abort_unless($asset->uploaded_by === $request->user()->id || $role?->value === 'owner', 403, 'Hanya pengunggah atau pemilik yang bisa menghapus aset ini.');
        abort_if(
            AssetUsage::inUse($notebook, $asset->id),
            422, 'Aset masih dipakai oleh snapshot, rekaman, atau pratinjau halaman.'
        );

        Storage::disk($asset->disk)->delete($asset->path);
        $asset->delete();
        Activity::log($notebook, $request->user(), 'asset.deleted', ['asset_id' => $asset->id]);
        Realtime::notebook($notebook, 'asset.deleted', ['asset_id' => $asset->id], $request->user());

        return response()->json(['message' => 'Aset dihapus.']);
    }
}
