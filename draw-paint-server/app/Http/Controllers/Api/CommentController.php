<?php

namespace App\Http\Controllers\Api;

use App\Collab\Activity;
use App\Collab\Mentions;
use App\Collab\Realtime;
use App\Enums\Role;
use App\Http\Controllers\Controller;
use App\Http\Resources\CommentResource;
use App\Models\Alert;
use App\Models\Comment;
use App\Models\Notebook;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\AnonymousResourceCollection;
use Illuminate\Support\Facades\Gate;

/**
 * Comments pinned to a page. Every member may comment, including viewers, so readers can ask
 * questions without drawing on the page. Authors edit their own text; the author of a thread
 * or any editor can resolve it; authors and the owner can delete.
 */
class CommentController extends Controller
{
    public function index(Request $request, Notebook $notebook): AnonymousResourceCollection
    {
        Gate::authorize('view', $notebook);
        $request->validate(['page_id' => ['sometimes', 'string', 'size:26']]);

        return CommentResource::collection($notebook->comments()
            ->when($request->filled('page_id'), fn ($q) => $q->where('page_id', $request->input('page_id')))
            ->with('user')->oldest()->limit(config('collab.limits.comments_per_notebook'))->get());
    }

    public function store(Request $request, Notebook $notebook): JsonResponse
    {
        Gate::authorize('view', $notebook);
        $data = $request->validate([
            'body' => ['required', 'string', 'max:2000'],
            'parent_id' => ['sometimes', 'nullable', 'string', 'size:26'],
            'page_id' => ['required_without:parent_id', 'nullable', 'string', 'size:26'],
            'x' => ['required_without:parent_id', 'nullable', 'numeric', 'between:-100000,100000'],
            'y' => ['required_without:parent_id', 'nullable', 'numeric', 'between:-100000,100000'],
        ]);
        abort_if(
            $notebook->comments()->count() >= config('collab.limits.comments_per_notebook'),
            422, 'Batas jumlah komentar di buku ini tercapai.'
        );

        if (! empty($data['parent_id'])) {
            $parent = $notebook->comments()->whereKey($data['parent_id'])->first();
            abort_if(! $parent || ! $parent->isRoot(), 422, 'Komentar yang dibalas tidak ditemukan.');
            $attrs = ['page_id' => $parent->page_id, 'parent_id' => $parent->id, 'x' => null, 'y' => null];
        } else {
            abort_unless($notebook->pages()->whereKey($data['page_id'])->exists(), 422, 'Halaman tidak ditemukan di buku ini.');
            $attrs = ['page_id' => $data['page_id'], 'parent_id' => null, 'x' => $data['x'], 'y' => $data['y']];
        }

        $comment = Comment::create([
            ...$attrs,
            'notebook_id' => $notebook->id,
            'user_id' => $request->user()->id,
            'body' => $body = trim($data['body']),
            'mentions' => Mentions::in($body, $notebook, $request->user()->id) ?: null,
        ])->load('user');

        Activity::log($notebook, $request->user(), 'comment.created', ['comment_id' => $comment->id, 'page_id' => $comment->page_id]);
        $this->announce($notebook, $comment, $request);
        $this->alert($notebook, $comment, Mentions::audience($comment, $notebook));

        return (new CommentResource($comment))->response()->setStatusCode(201);
    }

    public function update(Request $request, Notebook $notebook, Comment $comment): CommentResource
    {
        Gate::authorize('view', $notebook);
        $data = $request->validate([
            'body' => ['sometimes', 'string', 'max:2000'],
            'resolved' => ['sometimes', 'boolean'],
        ]);
        $user = $request->user();

        if (array_key_exists('body', $data)) {
            abort_unless($comment->user_id === $user->id, 403, 'Hanya penulis yang bisa mengubah komentar ini.');
            $known = array_column($comment->mentions ?? [], 'id');
            $comment->body = trim($data['body']);
            $comment->mentions = Mentions::in($comment->body, $notebook, $user->id) ?: null;
            $added = array_diff(array_column($comment->mentions ?? [], 'id'), $known);
        }
        if (array_key_exists('resolved', $data)) {
            abort_unless($comment->isRoot(), 422, 'Hanya komentar utama yang bisa ditandai selesai.');
            abort_unless($comment->user_id === $user->id || $notebook->roleOf($user)?->canEdit(), 403, 'Hanya penulis atau editor yang bisa menandai selesai.');
            $comment->forceFill($data['resolved']
                ? ['resolved_at' => now(), 'resolved_by' => $user->id]
                : ['resolved_at' => null, 'resolved_by' => null]);
        }
        $comment->save();
        $this->announce($notebook, $comment, $request);
        // Someone mentioned while editing hears about it too.
        $this->alert($notebook, $comment, array_fill_keys($added ?? [], Alert::MENTION));

        return new CommentResource($comment->load('user'));
    }

    public function destroy(Request $request, Notebook $notebook, Comment $comment): JsonResponse
    {
        Gate::authorize('view', $notebook);
        abort_unless(
            $comment->user_id === $request->user()->id || $notebook->roleOf($request->user()) === Role::Owner,
            403, 'Hanya penulis atau pemilik buku yang bisa menghapus komentar ini.'
        );
        $comment->delete();
        $this->announce($notebook, $comment, $request, deleted: true);

        return response()->json(['message' => 'Komentar dihapus.']);
    }

    /**
     * @param  array<int, string>  $audience  user id => kind
     */
    private function alert(Notebook $notebook, Comment $comment, array $audience): void
    {
        foreach ($audience as $userId => $kind) {
            // A mention added later upgrades the alert the person already had.
            Alert::where(['user_id' => $userId, 'comment_id' => $comment->id])->delete();
            Alert::create(['user_id' => $userId, 'notebook_id' => $notebook->id, 'comment_id' => $comment->id, 'kind' => $kind]);
            Realtime::user($userId, 'alert', ['notebook_id' => $notebook->id, 'comment_id' => $comment->id, 'kind' => $kind]);
        }
    }

    private function announce(Notebook $notebook, Comment $comment, Request $request, bool $deleted = false): void
    {
        Realtime::notebook($notebook, 'comment.changed', [
            'comment_id' => $comment->id,
            'page_id' => $comment->page_id,
            'deleted' => $deleted,
        ], $request->user());
    }
}
