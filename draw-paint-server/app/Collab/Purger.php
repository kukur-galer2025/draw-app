<?php

namespace App\Collab;

use App\Models\Asset;
use App\Models\Notebook;
use App\Models\Upload;
use Illuminate\Support\Facades\Storage;

/** Permanently removes a notebook with its files. */
class Purger
{
    public function purge(Notebook $notebook): void
    {
        Asset::where('notebook_id', $notebook->getKey())
            ->select(['id', 'disk', 'path'])
            ->chunkById(200, function ($assets) {
                foreach ($assets as $asset) {
                    Storage::disk($asset->disk)->delete($asset->path);
                }
            });

        $disk = Storage::disk(config('collab.assets.disk'));
        Upload::where('notebook_id', $notebook->getKey())->get()
            ->each(fn (Upload $u) => $disk->deleteDirectory($u->chunkDir()));
        $disk->deleteDirectory('notebooks/'.$notebook->getKey());

        $notebook->forceDelete();
    }
}
