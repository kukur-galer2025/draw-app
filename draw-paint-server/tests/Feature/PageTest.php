<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Events\NotebookChanged;
use App\Models\Comment;
use App\Models\Page;
use App\Models\Recording;
use Illuminate\Http\UploadedFile;
use Illuminate\Support\Facades\Event;
use Tests\TestCase;

class PageTest extends TestCase
{
    private function positions($nb): array
    {
        return $nb->pages()->get()->pluck('position', 'id')->all();
    }

    public function test_add_pages_at_end_and_in_between(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);
        [$p0, $p1] = $nb->pages()->pluck('id')->all();

        $end = $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/pages")->assertCreated()->assertJsonPath('data.position', 2)->json('data.id');
        $mid = $this->postJson("/api/v1/notebooks/{$nb->id}/pages", ['position' => 1, 'paper' => ['pattern' => 'GRID']])
            ->assertCreated()->assertJsonPath('data.position', 1)->assertJsonPath('data.paper.pattern', 'GRID')->json('data.id');

        $this->assertSame([$p0, $mid, $p1, $end], $nb->pages()->pluck('id')->all());
        $this->assertSame([0, 1, 2, 3], array_values($this->positions($nb)));
        Event::assertDispatched(NotebookChanged::class, fn ($e) => $e->kind === 'pages.changed' && count($e->data['pages']) === 4);
    }

    public function test_page_create_is_idempotent_with_client_ref(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $a = $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/pages", ['client_ref' => 'p-local-7'])->assertCreated()->json('data.id');
        $b = $this->postJson("/api/v1/notebooks/{$nb->id}/pages", ['client_ref' => 'p-local-7'])->assertOk()->json('data.id');
        $this->assertSame($a, $b);
        $this->assertSame(2, $nb->pages()->count());
    }

    public function test_reorder_requires_every_page_once(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 3]);
        $ids = $nb->pages()->pluck('id')->all();

        $this->as($owner)->putJson("/api/v1/notebooks/{$nb->id}/pages/order", ['order' => [$ids[0], $ids[1]]])->assertUnprocessable();
        $this->putJson("/api/v1/notebooks/{$nb->id}/pages/order", ['order' => [$ids[0], $ids[0], $ids[1]]])->assertUnprocessable();
        $this->putJson("/api/v1/notebooks/{$nb->id}/pages/order", ['order' => array_reverse($ids)])->assertOk();
        $this->assertSame(array_reverse($ids), $nb->pages()->pluck('id')->all());
    }

    public function test_delete_closes_gap_restore_reopens_and_last_page_stays(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 3]);
        [$a, $b, $c] = $nb->pages()->pluck('id')->all();

        $this->as($owner)->deleteJson("/api/v1/notebooks/{$nb->id}/pages/{$b}")->assertOk();
        $this->assertSame([$a => 0, $c => 1], $this->positions($nb));

        $this->postJson("/api/v1/notebooks/{$nb->id}/pages/{$b}/restore")->assertOk();
        $this->assertSame([$a, $b, $c], $nb->pages()->pluck('id')->all());

        $this->deleteJson("/api/v1/notebooks/{$nb->id}/pages/{$a}")->assertOk();
        $this->deleteJson("/api/v1/notebooks/{$nb->id}/pages/{$b}")->assertOk();
        $this->deleteJson("/api/v1/notebooks/{$nb->id}/pages/{$c}")->assertUnprocessable();
    }

    public function test_page_of_other_notebook_is_not_reachable(): void
    {
        $owner = $this->user();
        $nb1 = $this->notebookOf($owner);
        $nb2 = $this->notebookOf($owner);
        $foreign = $this->firstPageId($nb2);

        $this->as($owner)->patchJson("/api/v1/notebooks/{$nb1->id}/pages/{$foreign}", ['paper' => null])->assertNotFound();
        $this->deleteJson("/api/v1/notebooks/{$nb1->id}/pages/{$foreign}")->assertNotFound();
    }

    public function test_page_limit(): void
    {
        config(['collab.limits.pages_per_notebook' => 2]);
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/pages")->assertCreated();
        $this->postJson("/api/v1/notebooks/{$nb->id}/pages")->assertUnprocessable();
    }

    public function test_editor_can_edit_pages_viewer_cannot(): void
    {
        $owner = $this->user();
        $editor = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $editor, Role::Editor);
        $this->share($nb, $viewer, Role::Viewer);

        $this->as($editor)->postJson("/api/v1/notebooks/{$nb->id}/pages")->assertCreated();
        $this->as($viewer)->getJson("/api/v1/notebooks/{$nb->id}/pages")->assertOk()->assertJsonCount(2, 'data');
        $this->putJson("/api/v1/notebooks/{$nb->id}/pages/order", ['order' => $nb->pages()->pluck('id')->all()])->assertForbidden();
    }

    private function png(int $color): string
    {
        $img = imagecreatetruecolor(8, 8);
        imagefill($img, 0, 0, $color);
        ob_start();
        imagepng($img);

        return ob_get_clean();
    }

    private function thumbnail($nb, int $color): string
    {
        return $this->post("/api/v1/notebooks/{$nb->id}/assets", [
            'file' => UploadedFile::fake()->createWithContent('p.png', $this->png($color)), 'kind' => 'thumbnail',
        ], ['Accept' => 'application/json'])->assertSuccessful()->json('data.id');
    }

    public function test_page_text_travels_with_the_newest_preview(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $url = "/api/v1/notebooks/{$nb->id}/pages/{$page}/preview";
        $this->as($owner);

        $this->putJson($url, ['asset_id' => $this->thumbnail($nb, 0xFF0000), 'width' => 800, 'height' => 1100, 'updated_at' => 2000,
            'text' => [['t' => 'Limit kiri', 'b' => [1, 2, 3, 4]], ['t' => 'tanpa kotak']]])
            ->assertOk()->assertJsonMissingPath('preview.text');
        $this->assertSame([['t' => 'Limit kiri', 'b' => [1, 2, 3, 4]], ['t' => 'tanpa kotak', 'b' => null]], Page::find($page)->text);

        // An older render does not replace the text either; bad lines are rejected.
        $this->putJson($url, ['asset_id' => $this->thumbnail($nb, 0x00FF00), 'width' => 800, 'height' => 1100, 'updated_at' => 1000,
            'text' => [['t' => 'lama']]])->assertOk();
        $this->assertSame('Limit kiri', Page::find($page)->text[0]['t']);
        $this->putJson($url, ['asset_id' => $this->thumbnail($nb, 0x0000FF), 'width' => 800, 'height' => 1100, 'updated_at' => 3000,
            'text' => [['t' => 'x', 'b' => [1, 2]]]])->assertUnprocessable();
    }

    public function test_a_preview_from_the_browser_keeps_the_recognized_handwriting(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $url = "/api/v1/notebooks/{$nb->id}/pages/{$page}/preview";
        $size = ['width' => 800, 'height' => 1100];
        $this->as($owner);
        $this->putJson($url, ['asset_id' => $this->thumbnail($nb, 0xFF0000), ...$size, 'updated_at' => 1000,
            'text' => [['t' => 'Tulisan tangan', 'b' => [1, 2, 3, 4]]]])->assertOk();

        $this->putJson($url, ['asset_id' => $this->thumbnail($nb, 0x00FF00), ...$size, 'updated_at' => 2000, 'keep_text' => true])
            ->assertOk()->assertJsonMissingPath('preview.keep_text');
        $this->assertSame([['t' => 'Tulisan tangan', 'b' => [1, 2, 3, 4]]], Page::find($page)->text);

        $this->putJson($url, ['asset_id' => $this->thumbnail($nb, 0x0000FF), ...$size, 'updated_at' => 3000, 'keep_text' => true,
            'text' => [['t' => 'Tulisan tangan', 'b' => [9, 9, 9, 9]], ['t' => 'Ketikan', 'b' => [5, 6, 7, 8]]]])->assertOk();
        $this->assertSame([['t' => 'Tulisan tangan', 'b' => [1, 2, 3, 4]], ['t' => 'Ketikan', 'b' => [5, 6, 7, 8]]], Page::find($page)->text);
    }

    public function test_page_preview_keeps_newest_render_and_frees_the_old_image(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $viewer, Role::Viewer);
        $page = $this->firstPageId($nb);
        $url = "/api/v1/notebooks/{$nb->id}/pages/{$page}/preview";

        $this->as($owner);
        $first = $this->thumbnail($nb, 0xFF0000);
        $second = $this->thumbnail($nb, 0x00FF00);
        $image = $this->post("/api/v1/notebooks/{$nb->id}/assets", [
            'file' => UploadedFile::fake()->createWithContent('i.png', $this->png(0x0000FF)), 'kind' => 'image',
        ], ['Accept' => 'application/json'])->json('data.id');

        $this->putJson($url, ['asset_id' => $image, 'width' => 1654, 'height' => 2339, 'updated_at' => 1])->assertUnprocessable();
        $this->putJson($url, ['asset_id' => $first, 'width' => 1654, 'height' => 2339, 'updated_at' => 1000])
            ->assertOk()->assertJsonPath('preview.asset_id', $first);
        $this->putJson($url, ['asset_id' => $second, 'width' => 1654, 'height' => 2339, 'updated_at' => 2000])
            ->assertOk()->assertJsonPath('preview.asset_id', $second);
        $this->assertDatabaseMissing('assets', ['id' => $first]);

        // A render that is older than the stored one is ignored.
        $late = $this->thumbnail($nb, 0x123456);
        $this->putJson($url, ['asset_id' => $late, 'width' => 1654, 'height' => 2339, 'updated_at' => 1500])
            ->assertOk()->assertJsonPath('preview.asset_id', $second);

        // The image in use cannot be deleted directly; members see the preview on the page list.
        $this->deleteJson("/api/v1/notebooks/{$nb->id}/assets/{$second}")->assertUnprocessable();
        $this->as($viewer)->getJson("/api/v1/notebooks/{$nb->id}/pages")
            ->assertOk()->assertJsonPath('data.0.preview.asset_id', $second)->assertJsonPath('data.0.preview.width', 1654);
        $this->putJson($url, ['asset_id' => $second, 'width' => 1, 'height' => 1, 'updated_at' => 9000])->assertForbidden();
    }

    public function test_a_whiteboard_preview_says_which_part_of_the_board_it_shows(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $url = "/api/v1/notebooks/{$nb->id}/pages/{$page}/preview";
        $this->as($owner);
        $image = $this->thumbnail($nb, 0xFF0000);
        $part = ['asset_id' => $image, 'width' => 400, 'height' => 280, 'left' => 1400, 'top' => 1460];

        $this->putJson($url, [...$part, 'left' => -100001, 'updated_at' => 1])->assertUnprocessable();
        $this->putJson($url, [...$part, 'updated_at' => 1])
            ->assertOk()->assertJsonPath('preview.left', 1400)->assertJsonPath('preview.top', 1460);
        $this->putJson($url, ['asset_id' => $image, 'width' => 1654, 'height' => 2339, 'updated_at' => 2])
            ->assertOk()->assertJsonMissingPath('preview.left');
    }

    public function test_a_turned_page_takes_its_comments_and_recording_marks_along(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);
        [$old, $other] = $nb->pages()->pluck('id')->all();
        $base = "/api/v1/notebooks/{$nb->id}";
        $root = $this->as($owner)->postJson("$base/comments", ['page_id' => $old, 'x' => 10, 'y' => 20, 'body' => 'Cek ini'])->assertCreated()->json('data.id');
        $reply = $this->postJson("$base/comments", ['parent_id' => $root, 'body' => 'Sudah'])->assertCreated()->json('data.id');
        $away = $this->postJson("$base/comments", ['page_id' => $other, 'x' => 1, 'y' => 2, 'body' => 'Lain'])->assertCreated()->json('data.id');
        $rec = $this->postJson("$base/recordings", ['title' => 'Rapat', 'client_ref' => 'r1', 'marks' => [
            ['page_id' => $old, 't' => 100, 'bounds' => [10, 20, 50, 40]], ['page_id' => $old, 't' => 200], ['page_id' => $other, 't' => 300, 'bounds' => [1, 2, 3, 4]],
        ]])->assertCreated()->json('data.id');
        $written = Comment::find($root)->updated_at;

        $this->travel(1)->hours();
        $body = ['client_ref' => 'putar-1', 'position' => 0, 'turned' => ['from' => $old, 'turn' => 90, 'width' => 600, 'height' => 300]];
        $new = $this->postJson("$base/pages", $body)->assertCreated()->assertJsonPath('data.turned', [['from' => $old, 'turn' => 90]])->json('data.id');

        $comment = Comment::find($root);
        $this->assertSame([$new, 280.0, 10.0], [$comment->page_id, (float) $comment->x, (float) $comment->y]);
        $this->assertTrue($written->equalTo($comment->updated_at));
        $this->assertSame([$new, null], [Comment::find($reply)->page_id, Comment::find($reply)->x]);
        $this->assertSame($other, Comment::find($away)->page_id);
        $this->assertEquals([
            ['page_id' => $new, 't' => 100, 'bounds' => [260, 10, 280, 50]], ['page_id' => $new, 't' => 200], ['page_id' => $other, 't' => 300, 'bounds' => [1, 2, 3, 4]],
        ], Recording::find($rec)->marks);
        Event::assertDispatched(NotebookChanged::class, fn ($e) => $e->kind === 'comment.changed' && $e->data['page_id'] === $new);
        Event::assertDispatched(NotebookChanged::class, fn ($e) => $e->kind === 'recording.changed' && $e->data['recording_id'] === $rec);

        // Sent again after a lost answer: nothing moves twice.
        $this->postJson("$base/pages", $body)->assertOk()->assertJsonPath('data.id', $new);
        $this->assertSame(280.0, (float) Comment::find($root)->x);

        // Turned once more: whoever still has the very first page can follow as well.
        $this->deleteJson("$base/pages/$old")->assertOk();
        $this->postJson("$base/pages", ['client_ref' => 'putar-2', 'turned' => ['from' => $new, 'turn' => 270, 'width' => 300, 'height' => 600]])
            ->assertCreated()->assertJsonPath('data.turned', [['from' => $new, 'turn' => 270], ['from' => $old, 'turn' => 0]]);
        $this->assertSame([10.0, 20.0], [(float) Comment::find($root)->x, (float) Comment::find($root)->y]);
    }

    public function test_a_turn_of_a_page_from_another_book_moves_nothing(): void
    {
        $owner = $this->user();
        $mine = $this->notebookOf($owner);
        $theirs = $this->notebookOf($this->user());
        $page = $this->firstPageId($theirs);

        $this->as($owner)->postJson("/api/v1/notebooks/{$mine->id}/pages", ['turned' => ['from' => $page, 'turn' => 90, 'width' => 6, 'height' => 3]])
            ->assertCreated()->assertJsonPath('data.turned', []);
        $this->postJson("/api/v1/notebooks/{$mine->id}/pages", ['turned' => ['from' => $page, 'turn' => 45, 'width' => 6, 'height' => 3]])
            ->assertUnprocessable()->assertJsonValidationErrors('turned.turn');
        $this->postJson("/api/v1/notebooks/{$mine->id}/pages", ['turned' => ['turn' => 90]])->assertUnprocessable();
    }
}
