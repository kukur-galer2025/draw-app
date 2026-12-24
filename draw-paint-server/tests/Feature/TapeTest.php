<?php

namespace Tests\Feature;

use App\Enums\Role;
use Tests\TestCase;

class TapeTest extends TestCase
{
    /**
     * @return array<string, mixed>
     */
    private function tape(string $page, array $over = []): array
    {
        return array_merge(['id' => 't1', 'page' => $page, 'l' => 10, 't' => 20, 'r' => 110, 'b' => 60, 'color' => -18611], $over);
    }

    public function test_tapes_are_personal_and_newest_wins(): void
    {
        $owner = $this->user();
        $friend = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $friend, Role::Viewer);
        $page = $this->firstPageId($nb);

        $this->as($owner)->putJson("/api/v1/notebooks/{$nb->id}/tapes", ['tapes' => [$this->tape($page)], 'updated_at' => 2000])
            ->assertOk()->assertJsonPath('updated_at', 2000)->assertJsonPath('tapes.0.r', 110);

        // An older change from another device is ignored and the newer copy comes back.
        $this->as($owner)->putJson("/api/v1/notebooks/{$nb->id}/tapes", ['tapes' => [], 'updated_at' => 1000])
            ->assertOk()->assertJsonPath('updated_at', 2000)->assertJsonCount(1, 'tapes');

        $this->as($owner)->getJson("/api/v1/notebooks/{$nb->id}/tapes")->assertOk()->assertJsonCount(1, 'tapes');
        $this->as($friend)->getJson("/api/v1/notebooks/{$nb->id}/tapes")->assertOk()
            ->assertJsonCount(0, 'tapes')->assertJsonPath('updated_at', 0);

        // The notebook list carries only the timestamp, for the owner's own tapes.
        $mine = collect($this->as($owner)->getJson('/api/v1/notebooks')->assertOk()->json('data'))->firstWhere('id', $nb->id);
        $this->assertSame(2000, $mine['tapes_updated_at']);
        $this->assertArrayNotHasKey('tapes', $mine);
        $theirs = collect($this->as($friend)->getJson('/api/v1/notebooks')->json('data'))->firstWhere('id', $nb->id);
        $this->assertSame(0, $theirs['tapes_updated_at']);
        $this->as($owner)->getJson("/api/v1/notebooks/{$nb->id}")->assertJsonPath('data.tapes_updated_at', 2000);
    }

    public function test_tapes_are_validated(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);

        $this->as($owner)->putJson("/api/v1/notebooks/{$nb->id}/tapes", ['tapes' => [$this->tape($page, ['r' => 5])], 'updated_at' => 1])
            ->assertUnprocessable()->assertJsonValidationErrors('tapes.0.r');
        $this->as($owner)->putJson("/api/v1/notebooks/{$nb->id}/tapes", ['tapes' => [$this->tape($page, ['color' => 'red'])], 'updated_at' => 1])
            ->assertUnprocessable()->assertJsonValidationErrors('tapes.0.color');
        $this->as($owner)->putJson("/api/v1/notebooks/{$nb->id}/tapes", ['updated_at' => 1])
            ->assertUnprocessable()->assertJsonValidationErrors('tapes');
    }

    public function test_outsiders_cannot_read_or_write_tapes(): void
    {
        $nb = $this->notebookOf($this->user());
        $stranger = $this->user();

        $this->as($stranger)->getJson("/api/v1/notebooks/{$nb->id}/tapes")->assertNotFound();
        $this->as($stranger)->putJson("/api/v1/notebooks/{$nb->id}/tapes", ['tapes' => [], 'updated_at' => 1])->assertNotFound();
    }
}
