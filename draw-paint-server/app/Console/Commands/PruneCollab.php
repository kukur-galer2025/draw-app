<?php

namespace App\Console\Commands;

use App\Collab\AssetUsage;
use App\Collab\Purger;
use App\Models\Alert;
use App\Models\Asset;
use App\Models\Invite;
use App\Models\Notebook;
use App\Models\NotebookEvent;
use App\Models\Op;
use App\Models\Page;
use App\Models\Snapshot;
use App\Models\Story;
use App\Models\Upload;
use Carbon\CarbonInterface;
use Illuminate\Console\Command;
use Illuminate\Support\Facades\Storage;

/** Daily housekeeping: trash, old page contents, stale uploads, dead invites, expired stories, old activity. */
class PruneCollab extends Command
{
    protected $signature = 'collab:prune';

    protected $description = 'Purge old trash, old page contents, stale uploads, dead invites and old activity';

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

        $contents = $this->thinSnapshots($trashCutoff);
        $this->releaseSnapshotAssets();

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

        // One by one, because the files go with the row.
        $stories = Story::where('expires_at', '<', now())
            ->orWhere(fn ($q) => $q->whereNull('published_at')->where('updated_at', '<', now()->subHours(config('collab.assets.stale_upload_hours'))))
            ->get()->each->delete()->count();

        $events = NotebookEvent::where('created_at', '<', now()->subDays(365))->delete();

        Alert::where('created_at', '<', now()->subDays(90))->delete();

        $this->info("Buku: {$notebooks}, halaman: {$pages}, isi lama: {$contents}, upload: {$uploads}, undangan: {$invites}, cerita: {$stories}, aktivitas: {$events}");

        return self::SUCCESS;
    }

    /**
     * Every change to a page is a whole new content. All of the last day stay, then the last one
     * of each day until the trash period is over. The current content of a page always stays.
     */
    private function thinSnapshots(CarbonInterface $trashCutoff): int
    {
        $recent = now()->subDay();
        $removed = 0;

        Page::withTrashed()->whereNotNull('snapshot_asset_id')
            ->whereHas('snapshots', fn ($q) => $q->where('created_at', '<', $recent)->whereColumn('asset_id', '!=', 'pages.snapshot_asset_id'))
            ->select(['id', 'snapshot_asset_id'])
            ->chunkById(200, function ($pages) use ($recent, $trashCutoff, &$removed) {
                foreach ($pages as $page) {
                    [$old, $kept] = $page->snapshots()->reorder('created_at', 'desc')->orderByDesc('id')
                        ->where('created_at', '<', $recent)->where('asset_id', '!=', $page->snapshot_asset_id)
                        ->get(['id', 'created_at'])
                        ->partition(fn (Snapshot $s) => $s->created_at->lt($trashCutoff));
                    $extra = $kept->groupBy(fn (Snapshot $s) => $s->created_at->toDateString())->flatMap(fn ($day) => $day->slice(1));
                    $removed += Snapshot::whereKey($old->concat($extra)->pluck('id'))->delete();
                }
            });

        return $removed;
    }

    /** Page contents nothing points at any more: thinned out, of a purged page, or never accepted. */
    private function releaseSnapshotAssets(): void
    {
        Asset::with('notebook')->whereHas('notebook')
            ->where('kind', 'snapshot')->where('updated_at', '<', now()->subDay())
            ->whereNotIn('id', Snapshot::select('asset_id'))
            ->chunkById(200, fn ($assets) => $assets->each(fn (Asset $a) => AssetUsage::releaseIfUnused($a->notebook, $a->id)));
    }
}
