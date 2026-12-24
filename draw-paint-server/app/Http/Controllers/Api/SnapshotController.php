<?php

namespace App\Http\Controllers\Api;

use App\Collab\Activity;
use App\Collab\Realtime;
use App\Http\Controllers\Controller;
use App\Http\Resources\AssetResource;
use App\Models\Notebook;
use App\Models\Page;
use App\Models\Snapshot;
use Illuminate\Http\Exceptions\HttpResponseException;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\Gate;

/**
 * A snapshot is a rendered state of a page up to op `seq`. New devices load
 * the newest snapshot and replay only later ops; old ops can be compacted.
 * The list doubles as the page's version history.
 */
class SnapshotController extends Controller
{
    public function index(Request $request, Notebook $notebook, Page $page): JsonResponse
    {
        Gate::authorize('view', $notebook);

        return response()->json(['data' => $page->snapshots()->with('asset')->limit(100)->get()->map(fn (Snapshot $s) => [
            'id' => $s->id,
            'seq' => $s->seq,
            'created_by' => $s->created_by,
            'created_at' => $s->created_at?->toIso8601String(),
            'asset' => (new AssetResource($s->asset))->toArray($request),
        ])]);
    }

    public function store(Request $request, Notebook $notebook, Page $page): JsonResponse
    {
        Gate::authorize('edit', $notebook);
        $data = $request->validate([
            'asset_id' => ['required', 'string', 'size:26'],
            'seq' => ['required', 'integer', 'min:0'],
            'base_asset_id' => ['sometimes', 'nullable', 'string', 'size:26'],
        ]);
        $asset = $notebook->assets()->whereKey($data['asset_id'])->first();
        abort_if(! $asset, 422, 'Aset snapshot tidak ditemukan di buku ini.');
        abort_if($asset->kind !== 'snapshot', 422, 'Aset harus berjenis snapshot.');
        abort_if($data['seq'] > $notebook->fresh()->head_seq, 422, 'Seq snapshot melebihi seq terakhir buku.');

        $snapshot = DB::transaction(function () use ($page, $notebook, $asset, $data, $request) {
            $locked = Page::whereKey($page->id)->lockForUpdate()->first();
            if ($this->isStale($locked, $data, $asset->id)) {
                throw new HttpResponseException(response()->json([
                    'message' => 'Sudah ada snapshot yang lebih baru untuk halaman ini.',
                    'code' => 'snapshot_conflict',
                    'snapshot' => ['asset_id' => $locked->snapshot_asset_id, 'seq' => $locked->snapshot_seq],
                ], 409));
            }
            $snapshot = Snapshot::create([
                'notebook_id' => $notebook->id,
                'page_id' => $page->id,
                'asset_id' => $asset->id,
                'seq' => $data['seq'],
                'created_by' => $request->user()->id,
            ]);
            $locked->forceFill(['snapshot_asset_id' => $asset->id, 'snapshot_seq' => $data['seq']])->save();

            return $snapshot;
        });

        Activity::log($notebook, $request->user(), 'snapshot.created', ['page_id' => $page->id, 'seq' => $data['seq']]);
        Realtime::notebook($notebook, 'snapshot.created', ['page_id' => $page->id, 'asset_id' => $asset->id, 'seq' => $data['seq']], $request->user());

        return response()->json(['id' => $snapshot->id, 'page_id' => $page->id, 'asset_id' => $asset->id, 'seq' => $snapshot->seq], 201);
    }

    /**
     * A snapshot is stale when its seq is older than the page's snapshot, or when the
     * client sent the snapshot it started editing from (`base_asset_id`) and another
     * member has saved a different one since. The client then merges and retries.
     *
     * @param  array{seq: int, base_asset_id?: string|null}  $data
     */
    private function isStale(Page $page, array $data, string $assetId): bool
    {
        if ($data['seq'] < $page->snapshot_seq) {
            return true;
        }
        if (! array_key_exists('base_asset_id', $data) || $page->snapshot_asset_id === null) {
            return false;
        }

        return $page->snapshot_asset_id !== $data['base_asset_id'] && $page->snapshot_asset_id !== $assetId;
    }
}
