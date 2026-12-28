<?php

namespace App\Collab;

use App\Models\Comment;
use App\Models\Notebook;
use App\Models\Page;
use App\Models\Recording;

/**
 * A page that was turned comes back as a new page. What members attached to the old one
 * (comments and recording marks) moves along, turned with it.
 */
class PageTurn
{
    /** Older replacements than this are not worth remembering. */
    private const KEPT = 8;

    /**
     * @param  int  $turn  degrees clockwise
     * @param  int  $width  width of the page before it was turned
     */
    private function __construct(private readonly int $turn, private readonly int $width, private readonly int $height) {}

    /**
     * Moves everything from the page the client names to its replacement.
     *
     * @param  array{from: string, turn: int, width: int, height: int}  $turned
     * @return array{comments: array<int, string>, recordings: array<int, string>} ids that changed
     */
    public static function follow(Notebook $notebook, Page $page, array $turned): array
    {
        // The old page may be gone already, or belong to another book: then there is nothing to move.
        $old = Page::withTrashed()->where('notebook_id', $notebook->id)->whereKey($turned['from'])->first();
        if ($old === null || $old->is($page)) {
            return ['comments' => [], 'recordings' => []];
        }

        $turn = new self((int) $turned['turn'], (int) $turned['width'], (int) $turned['height']);
        $earlier = array_map(
            fn (array $t): array => ['from' => $t['from'], 'turn' => ($t['turn'] + $turn->turn) % 360],
            $old->turned ?? [],
        );
        $page->update(['turned' => array_slice([['from' => $old->id, 'turn' => $turn->turn], ...$earlier], 0, self::KEPT)]);

        return ['comments' => $turn->comments($old, $page), 'recordings' => $turn->recordings($notebook, $old, $page)];
    }

    /** @return array<int, string> */
    private function comments(Page $old, Page $page): array
    {
        $comments = Comment::where('page_id', $old->id)->lockForUpdate()->get(['id', 'x', 'y']);
        foreach ($comments as $comment) {
            [$x, $y] = $comment->x === null || $comment->y === null ? [null, null] : $this->point($comment->x, $comment->y);
            // Not an edit by its writer, so the time stays as it was.
            Comment::whereKey($comment->id)->toBase()->update(['page_id' => $page->id, 'x' => $x, 'y' => $y]);
        }

        return $comments->pluck('id')->all();
    }

    /** @return array<int, string> */
    private function recordings(Notebook $notebook, Page $old, Page $page): array
    {
        $changed = [];
        foreach (Recording::where('notebook_id', $notebook->id)->whereNotNull('marks')->lockForUpdate()->get(['id', 'marks']) as $recording) {
            $marks = array_map(function (array $mark) use ($old, $page): array {
                if (($mark['page_id'] ?? null) !== $old->id) {
                    return $mark;
                }
                $mark['page_id'] = $page->id;
                if (isset($mark['bounds'])) {
                    $mark['bounds'] = $this->box($mark['bounds']);
                }

                return $mark;
            }, $recording->marks);
            if ($marks !== $recording->marks) {
                $recording->update(['marks' => $marks]);
                $changed[] = $recording->id;
            }
        }

        return $changed;
    }

    /** @return array{0: float, 1: float} */
    private function point(float $x, float $y): array
    {
        return match ($this->turn) {
            90 => [$this->height - $y, $x],
            180 => [$this->width - $x, $this->height - $y],
            270 => [$y, $this->width - $x],
            default => [$x, $y],
        };
    }

    /**
     * @param  array<int, int|float>  $box  left, top, right, bottom
     * @return array<int, float>
     */
    private function box(array $box): array
    {
        [$x0, $y0] = $this->point((float) $box[0], (float) $box[1]);
        [$x1, $y1] = $this->point((float) $box[2], (float) $box[3]);

        return [min($x0, $x1), min($y0, $y1), max($x0, $x1), max($y0, $y1)];
    }
}
