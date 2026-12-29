<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Models\Comment;
use App\Models\Page;
use Tests\TestCase;

class CommentTest extends TestCase
{
    public function test_viewer_can_comment_and_reply_and_members_see_the_thread(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);
        $this->share($nb, $viewer, Role::Viewer);
        $page = $this->firstPageId($nb);
        $base = "/api/v1/notebooks/{$nb->id}/comments";

        $root = $this->as($viewer)->postJson($base, ['page_id' => $page, 'x' => 120, 'y' => 340, 'body' => ' Ini maksudnya apa? '])
            ->assertCreated()->assertJsonPath('data.body', 'Ini maksudnya apa?')
            ->assertJsonPath('data.user.id', $viewer->id)->json('data.id');

        // A reply inherits the page and has no position, even if one is sent.
        $this->as($owner)->postJson($base, ['parent_id' => $root, 'body' => 'Lihat hal. 2', 'x' => 1, 'y' => 1])
            ->assertCreated()->assertJsonPath('data.page_id', $page)->assertJsonPath('data.x', null);
        $reply = Comment::where('parent_id', $root)->value('id');
        $this->postJson($base, ['parent_id' => $reply, 'body' => 'Balasan bertingkat'])->assertUnprocessable();

        $this->as($viewer)->getJson("$base?page_id={$page}")->assertOk()->assertJsonCount(2, 'data');
        $other = Page::where('notebook_id', $nb->id)->where('id', '!=', $page)->value('id');
        $this->getJson("$base?page_id={$other}")->assertOk()->assertJsonCount(0, 'data');
    }

    public function test_root_comment_needs_a_page_of_this_notebook_and_a_position(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $otherNb = $this->notebookOf($owner);
        $base = "/api/v1/notebooks/{$nb->id}/comments";

        $this->postJson($base, ['page_id' => $this->firstPageId($nb), 'body' => 'Tanpa posisi'])->assertUnprocessable();
        $this->postJson($base, ['page_id' => $this->firstPageId($nb), 'x' => 100001, 'y' => 1, 'body' => 'Terlalu jauh'])->assertUnprocessable();
        // Papan tulis tidak bertepi: isinya boleh di kiri dan di atas titik nolnya.
        $this->postJson($base, ['page_id' => $this->firstPageId($nb), 'x' => -5200.5, 'y' => -48000, 'body' => 'Jauh di kiri atas'])
            ->assertCreated()->assertJsonPath('data.x', -5200.5);
        $this->postJson($base, ['page_id' => $this->firstPageId($otherNb), 'x' => 1, 'y' => 1, 'body' => 'Halaman buku lain'])
            ->assertUnprocessable();
    }

    public function test_edit_resolve_and_delete_follow_the_roles(): void
    {
        $owner = $this->user();
        $editor = $this->user();
        $viewer = $this->user();
        $other = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $editor, Role::Editor);
        $this->share($nb, $viewer, Role::Viewer);
        $page = Page::findOrFail($this->firstPageId($nb));
        $comment = Comment::factory()->onPage($page)->create(['user_id' => $editor->id]);
        $url = "/api/v1/notebooks/{$nb->id}/comments/{$comment->id}";

        $this->as($viewer)->patchJson($url, ['body' => 'Diubah orang lain'])->assertForbidden();
        $this->patchJson($url, ['resolved' => true])->assertForbidden();
        $this->deleteJson($url)->assertForbidden();

        $this->as($editor)->patchJson($url, ['body' => 'Sudah diperbaiki'])->assertOk()->assertJsonPath('data.body', 'Sudah diperbaiki');
        $this->as($owner)->patchJson($url, ['resolved' => true])->assertOk()->assertJsonPath('data.resolved_by', $owner->id);
        $this->patchJson($url, ['resolved' => false])->assertOk()->assertJsonPath('data.resolved_at', null);

        $reply = Comment::factory()->replyTo($comment)->create(['user_id' => $viewer->id]);
        $this->patchJson("/api/v1/notebooks/{$nb->id}/comments/{$reply->id}", ['resolved' => true])->assertUnprocessable();

        // Non-members do not learn that the comment exists.
        $this->as($other)->patchJson($url, ['body' => 'x'])->assertNotFound();

        // The owner may delete anyone's comment; replies go with it.
        $this->as($owner)->deleteJson($url)->assertOk();
        $this->assertDatabaseMissing('comments', ['id' => $reply->id]);
    }

    public function test_comment_of_another_notebook_is_not_reachable(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $otherNb = $this->notebookOf($owner);
        $comment = Comment::factory()->onPage(Page::findOrFail($this->firstPageId($otherNb)))->create(['user_id' => $owner->id]);

        $this->patchJson("/api/v1/notebooks/{$nb->id}/comments/{$comment->id}", ['body' => 'x'])->assertNotFound();
    }
}
