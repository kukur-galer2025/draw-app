<?php

namespace App\Collab;

use App\Models\Asset;
use App\Models\Notebook;
use App\Models\Page;
use App\Models\Recording;
use App\Models\Snapshot;
use Illuminate\Support\Facades\Storage;

/** Where an asset is referenced. Assets are content-addressed, so one asset can serve several records. */
class AssetUsage
{
    /** Whether a snapshot, recording, recording segment or page preview still points at the asset. */
    public static function inUse(Notebook $notebook, string $assetId): bool
    {
        return Snapshot::where('asset_id', $assetId)->exists()
            || Recording::where('asset_id', $assetId)->exists()
            || Recording::where('notebook_id', $notebook->id)->whereJsonContains('segments', $assetId)->exists()
            || Page::withTrashed()->where('notebook_id', $notebook->id)->where('preview->asset_id', $assetId)->exists();
    }

    /** Delete the asset file and row when nothing references it any more. */
    public static function releaseIfUnused(Notebook $notebook, ?string $assetId): void
    {
        if ($assetId === null || self::inUse($notebook, $assetId)) {
            return;
        }
        $asset = Asset::where('notebook_id', $notebook->id)->whereKey($assetId)->first();
        if ($asset) {
            Storage::disk($asset->disk)->delete($asset->path);
            $asset->delete();
        }
    }
}
