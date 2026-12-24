<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Events\NotebookChanged;
use App\Models\Page;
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
}
