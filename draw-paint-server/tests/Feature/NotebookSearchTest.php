<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Models\Page;
use Tests\TestCase;

class NotebookSearchTest extends TestCase
{
    public function test_members_search_page_text_and_transcripts_ignoring_case_and_accents(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);
        $this->share($nb, $viewer, Role::Viewer);
        $pages = $nb->pages()->orderBy('position')->get();
        $pages[1]->forceFill(['text' => [
            ['t' => 'Teorema  Limit Kiri', 'b' => [10, 20, 300, 60]],
            ['t' => 'Café integral', 'b' => null],
        ]])->save();
        $rec = $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/recordings", ['title' => 'Kuliah 4'])->json('data.id');
        $this->putJson("/api/v1/notebooks/{$nb->id}/recordings/{$rec}/transcript", ['updated_at' => 1, 'language' => 'id-ID', 'segments' => [
            ['start_ms' => 0, 'end_ms' => 3000, 'text' => 'Selamat pagi'],
            ['start_ms' => 3000, 'end_ms' => 9000, 'text' => 'ini limit kiri'],
        ]])->assertOk();

        $hits = $this->as($viewer)->getJson("/api/v1/notebooks/{$nb->id}/search?q=".urlencode('limit KIRI'))
            ->assertOk()->assertJsonPath('truncated', false)->json('data');
        $this->assertSame([
            ['type' => 'page', 'page_id' => $pages[1]->id, 'position' => 1, 'text' => 'Teorema  Limit Kiri', 'bounds' => [10, 20, 300, 60]],
            ['type' => 'transcript', 'recording_id' => $rec, 'title' => 'Kuliah 4', 'start_ms' => 3000, 'text' => 'ini limit kiri'],
        ], $hits);
        $this->getJson("/api/v1/notebooks/{$nb->id}/search?q=cafe")->assertOk()->assertJsonCount(1, 'data');
        $this->getJson("/api/v1/notebooks/{$nb->id}/search?q=tidakada")->assertOk()->assertJsonCount(0, 'data');
    }

    public function test_search_needs_membership_and_a_real_query(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $this->as($owner)->getJson("/api/v1/notebooks/{$nb->id}/search?q=a")->assertUnprocessable();
        $this->getJson("/api/v1/notebooks/{$nb->id}/search?q=".urlencode('  ·  '))->assertUnprocessable();
        $this->as($this->user())->getJson("/api/v1/notebooks/{$nb->id}/search?q=limit")->assertNotFound();
    }

    public function test_page_text_stays_out_of_the_page_list(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        Page::whereKey($this->firstPageId($nb))->first()->forceFill(['text' => [['t' => 'rahasia kecil', 'b' => null]]])->save();
        $page = $this->as($owner)->getJson("/api/v1/notebooks/{$nb->id}/pages")->assertOk()->json('data.0');
        $this->assertArrayNotHasKey('text', $page);
    }
}
