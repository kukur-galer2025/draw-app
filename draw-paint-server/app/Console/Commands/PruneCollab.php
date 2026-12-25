<?php

namespace App\Console\Commands;

use App\Collab\Purger;
use App\Models\Alert;
use App\Models\Invite;
use App\Models\Notebook;
use App\Models\NotebookEvent;
use App\Models\Op;
use App\Models\Page;
use App\Models\Snapshot;
use App\Models\Upload;
use Illuminate\Console\Command;
use Illuminate\Support\Facades\Storage;

/** Daily housekeeping: trash, stale uploads, dead invites, old activity. */
class PruneCollab extends Command
{
    protected $signature = 'collab:prune';

    protected $description = 'Purge old trash, stale uploads, dead invites and old activity';

    public function handle(Purger $purger): int
    {
        $trashCutoff = now()->subDays(config('collab.trash_days'));

        $notebooks = 0;
        Notebook::onlyTrashed()->where('deleted_at', '<', $trashCutoff)->each(function (Notebook $n) use ($purger, &$notebooks) {
            $purger->purge($n);
            $notebooks++;
        });

        $pages = 0;
        Page::onlyTrashed()->where('deleted_at', '<', $trashCutoff)->select('id')
            ->chunkById(500, function ($chunk) use (&$pages) {
                $ids = $chunk->pluck('id');
                Op::whereIn('page_id', $ids)->delete();
                Snapshot::whereIn('page_id', $ids)->delete();
                $pages += Page::onlyTrashed()->whereIn('id', $ids)->forceDelete();
            });

        $disk = Storage::disk(config('collab.assets.disk'));
        $uploads = 0;
        Upload::where('created_at', '<', now()->subHours(config('collab.assets.stale_upload_hours')))
            ->each(function (Upload $u) use ($disk, &$uploads) {
                $disk->deleteDirectory($u->chunkDir());
                $u->delete();
                $uploads++;
            });

        $invites = Invite::where(fn ($q) => $q
            ->where('revoked_at', '<', now()->subDays(30))
            ->orWhere('expires_at', '<', now()->subDays(30)))->delete();

        $events = NotebookEvent::where('created_at', '<', now()->subDays(365))->delete();

        Alert::where('created_at', '<', now()->subDays(90))->delete();

        $this->info("Buku: {$notebooks}, halaman: {$pages}, upload: {$uploads}, undangan: {$invites}, aktivitas: {$events}");

        return self::SUCCESS;
    }
}
