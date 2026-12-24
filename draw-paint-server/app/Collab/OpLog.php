<?php

namespace App\Collab;

use App\Events\OpsAppended;
use App\Models\Notebook;
use App\Models\Op;
use App\Models\Page;
use App\Models\User;
use Illuminate\Support\Facades\DB;
use Illuminate\Validation\ValidationException;

/**
 * Append-only operation log, ordered per notebook by a gap-free `seq`.
 *
 * - The notebook row is locked while seqs are handed out, so seqs are
 *   contiguous and never reused, even with many writers.
 * - (notebook, user, client_op_id) is unique: a client can safely retry a
 *   batch after a timeout, already stored ops are answered with their seq.
 */
class OpLog
{
    /**
     * @param  array<int, array{client_op_id:string, type:string, page_id?:string|null, payload?:array|null}>  $ops
     *                                                                                                               Ops for a page that another member deleted are answered with
     *                                                                                                               `rejected: page_deleted` instead of failing the whole batch, so an
     *                                                                                                               offline queue never gets stuck.
     * @return array{head_seq:int, results:array<int, array{client_op_id:string, seq:int|null, duplicate:bool}>}
     */
    public function append(Notebook $notebook, User $user, array $ops): array
    {
        $deletedPages = $this->checkPages($notebook, $ops);

        [$results, $stored, $head] = DB::transaction(function () use ($notebook, $user, $ops, $deletedPages) {
            /** @var Notebook $locked */
            $locked = Notebook::whereKey($notebook->getKey())->lockForUpdate()->firstOrFail();

            $ids = array_column($ops, 'client_op_id');
            $existing = Op::where('notebook_id', $locked->getKey())
                ->where('user_id', $user->getKey())
                ->whereIn('client_op_id', $ids)
                ->pluck('seq', 'client_op_id');

            $seq = $locked->head_seq;
            $now = now();
            $rows = [];
            $results = [];
            $seen = [];
            foreach ($ops as $op) {
                $cid = $op['client_op_id'];
                if (isset($existing[$cid])) {
                    $results[] = ['client_op_id' => $cid, 'seq' => (int) $existing[$cid], 'duplicate' => true];

                    continue;
                }
                if (isset($op['page_id']) && isset($deletedPages[$op['page_id']])) {
                    $results[] = ['client_op_id' => $cid, 'seq' => null, 'duplicate' => false, 'rejected' => 'page_deleted'];

                    continue;
                }
                if (isset($seen[$cid])) {
                    $results[] = ['client_op_id' => $cid, 'seq' => $seen[$cid], 'duplicate' => true];

                    continue;
                }
                $seq++;
                $seen[$cid] = $seq;
                $rows[] = [
                    'notebook_id' => $locked->getKey(),
                    'seq' => $seq,
                    'page_id' => $op['page_id'] ?? null,
                    'user_id' => $user->getKey(),
                    'client_op_id' => $cid,
                    'type' => $op['type'],
                    'payload' => isset($op['payload']) ? json_encode($op['payload'], JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES) : null,
                    'created_at' => $now,
                ];
                $results[] = ['client_op_id' => $cid, 'seq' => $seq, 'duplicate' => false];
            }

            if ($rows) {
                foreach (array_chunk($rows, 100) as $chunk) {
                    Op::insert($chunk);
                }
                $locked->forceFill(['head_seq' => $seq, 'updated_at' => $now])->save();
            }

            return [$results, $rows, $locked->head_seq];
        }, 3);

        $notebook->head_seq = $head;

        if ($stored) {
            $this->announce($notebook, $user, $stored);
        }

        return ['head_seq' => $head, 'results' => $results];
    }

    /**
     * @return array{ops: array<int, array>, head_seq:int, has_more:bool, next_after:int, snapshot_required:array<int,string>}
     */
    public function since(Notebook $notebook, int $after, int $limit, ?string $pageId = null): array
    {
        $query = Op::where('notebook_id', $notebook->getKey())
            ->where('seq', '>', $after)
            ->orderBy('seq')
            ->limit($limit + 1);
        if ($pageId !== null) {
            $query->where('page_id', $pageId);
        }
        $ops = $query->get();
        $hasMore = $ops->count() > $limit;
        $ops = $ops->take($limit);

        // Pages whose early ops were compacted away: the client must load
        // the page snapshot before applying ops after the floor.
        $floors = Page::where('notebook_id', $notebook->getKey())
            ->where('ops_floor', '>', $after)
            ->when($pageId !== null, fn ($q) => $q->whereKey($pageId))
            ->pluck('id')->all();

        return [
            'ops' => $ops->map->toWire()->values()->all(),
            'head_seq' => (int) Notebook::whereKey($notebook->getKey())->value('head_seq'),
            'has_more' => $hasMore,
            'next_after' => $ops->isEmpty() ? $after : (int) $ops->last()->seq,
            'snapshot_required' => $floors,
        ];
    }

    /** @return array<string, true> ids of pages in this notebook that are in the trash */
    private function checkPages(Notebook $notebook, array $ops): array
    {
        $pageIds = array_values(array_unique(array_filter(array_column($ops, 'page_id'))));
        if (! $pageIds) {
            return [];
        }
        $pages = Page::withTrashed()->where('notebook_id', $notebook->getKey())->whereIn('id', $pageIds)->get(['id', 'deleted_at']);
        $missing = array_diff($pageIds, $pages->pluck('id')->all());
        if ($missing) {
            throw ValidationException::withMessages([
                'ops' => ['Halaman tidak ditemukan di buku ini: '.implode(', ', $missing)],
            ]);
        }

        return $pages->whereNotNull('deleted_at')->pluck('id')->flip()->map(fn () => true)->all();
    }

    private function announce(Notebook $notebook, User $user, array $rows): void
    {
        $wire = array_map(fn ($r) => [
            'seq' => $r['seq'],
            'page_id' => $r['page_id'],
            'user_id' => $r['user_id'],
            'client_op_id' => $r['client_op_id'],
            'type' => $r['type'],
            'payload' => $r['payload'] === null ? null : json_decode($r['payload'], true),
            'at' => $r['created_at']->getTimestampMs(),
        ], $rows);

        $bytes = strlen(json_encode($wire, JSON_UNESCAPED_UNICODE | JSON_UNESCAPED_SLASHES));
        $inline = $bytes <= config('collab.inline_ops_bytes') ? $wire : null;

        broadcast(new OpsAppended(
            $notebook->getKey(),
            $rows[0]['seq'],
            $rows[count($rows) - 1]['seq'],
            $user->getKey(),
            $inline,
        ))->toOthers();
    }
}
