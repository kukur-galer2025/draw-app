<?php

namespace App\Collab;

use App\Models\Alert;
use App\Models\Comment;
use App\Models\Notebook;

/** Finds @names in a comment. Matching happens here, so every client (also old ones) can mention people. */
class Mentions
{
    /**
     * @return list<array{id: int, name: string}>
     */
    public static function in(string $body, Notebook $notebook, ?int $except = null): array
    {
        if (! str_contains($body, '@')) {
            return [];
        }
        $people = $notebook->members()->with('user:id,name')->get()->pluck('user')->filter()
            // Longest first, so "@Sinta Dewi" is not taken for "@Sinta".
            ->sortByDesc(fn ($u) => mb_strlen($u->name))->groupBy(fn ($u) => mb_strtolower(trim($u->name)));

        $found = [];
        foreach ($people as $name => $users) {
            if ($name === '') {
                continue;
            }
            $body = preg_replace('/(?<![\p{L}\p{N}_.])@'.preg_quote((string) $name, '/').'(?![\p{L}\p{N}_])/iu', ' ', $body, -1, $count);
            if ($count > 0) {
                foreach ($users as $user) {
                    if ($user->id !== $except) {
                        $found[] = ['id' => $user->id, 'name' => trim($user->name)];
                    }
                }
            }
        }

        return $found;
    }

    /**
     * Who should hear about this comment, with the strongest reason: mentioned, reply in a thread
     * they take part in, or a new question in a notebook they belong to.
     *
     * @return array<int, string> user id => kind
     */
    public static function audience(Comment $comment, Notebook $notebook): array
    {
        $members = $notebook->members()->pluck('user_id')->map(fn ($id) => (int) $id);
        $kinds = $comment->isRoot()
            ? $members->mapWithKeys(fn (int $id) => [$id => Alert::COMMENT])->all()
            : Comment::where(fn ($q) => $q->whereKey($comment->parent_id)->orWhere('parent_id', $comment->parent_id))
                ->whereNotNull('user_id')->distinct()->pluck('user_id')
                ->map(fn ($id) => (int) $id)->intersect($members)
                ->mapWithKeys(fn (int $id) => [$id => Alert::REPLY])->all();
        foreach ($comment->mentions ?? [] as $m) {
            $kinds[$m['id']] = Alert::MENTION;
        }
        unset($kinds[(int) $comment->user_id]);

        return $kinds;
    }
}
