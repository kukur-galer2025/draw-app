<?php

namespace App\Console\Commands;

use App\Models\Op;
use App\Models\Page;
use Illuminate\Console\Command;

/**
 * Deletes ops already contained in a page snapshot (older than keep_days),
 * so the op table stays small no matter how long notebooks are used.
 */
class CompactOps extends Command
{
    protected $signature = 'collab:compact {--days= : keep ops newer than this many days} {--dry-run}';

    protected $description = 'Prune ops that are covered by page snapshots';

    public function handle(): int
    {
        $days = (int) ($this->option('days') ?? config('collab.ops.keep_days'));
        $cutoff = now()->subDays($days);
        $total = 0;

        Page::withTrashed()->where('snapshot_seq', '>', 0)->whereColumn('snapshot_seq', '>', 'ops_floor')
            ->select(['id', 'notebook_id', 'snapshot_seq', 'ops_floor'])
            ->chunkById(200, function ($pages) use ($cutoff, &$total) {
                foreach ($pages as $page) {
                    $query = Op::where('notebook_id', $page->notebook_id)
                        ->where('page_id', $page->id)
                        ->where('seq', '<=', $page->snapshot_seq)
                        ->where('created_at', '<', $cutoff);
                    $count = (clone $query)->count();
                    if ($count === 0) {
                        continue;
                    }
                    $total += $count;
                    if ($this->option('dry-run')) {
                        continue;
                    }
                    $floor = (int) (clone $query)->max('seq');
                    do {
                        $deleted = (clone $query)->limit(5000)->delete();
                    } while ($deleted > 0);
                    Page::withTrashed()->whereKey($page->id)->where('ops_floor', '<', $floor)->update(['ops_floor' => $floor]);
                }
            });

        $this->info(($this->option('dry-run') ? 'Akan dihapus' : 'Dihapus').": {$total} ops (lebih tua dari {$days} hari).");

        return self::SUCCESS;
    }
}
