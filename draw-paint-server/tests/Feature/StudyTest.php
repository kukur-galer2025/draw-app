<?php

namespace Tests\Feature;

use App\Enums\Role;
use Tests\TestCase;

class StudyTest extends TestCase
{
    private function card(string $id = 'k1', array $attrs = []): array
    {
        $side = ['page' => 'p1', 'l' => 10, 't' => 20, 'r' => 110.5, 'b' => 60];

        return array_merge(['id' => $id, 'front' => $side, 'back' => $side, 'created' => 1, 'due' => 2, 'interval' => 1, 'ease' => 2.5, 'reps' => 1, 'lapses' => 0], $attrs);
    }

    private function study(array $attrs = []): array
    {
        return array_merge(['base_version' => 0, 'cards' => [], 'exams' => [], 'moments' => []], $attrs);
    }

    public function test_study_data_is_private_to_the_member_and_versioned(): void
    {
        $owner = $this->user();
        $friend = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $friend, Role::Viewer);
        $url = "/api/v1/notebooks/{$nb->id}/study";

        $this->as($owner)->getJson($url)->assertOk()->assertJson(['cards' => [], 'exams' => [], 'version' => 0]);
        $this->assertStringContainsString('"moments":{}', $this->getJson($url)->getContent());

        $this->putJson($url, $this->study([
            'cards' => [$this->card()],
            'exams' => [['title' => 'UTS', 'date' => '2027-01-10']],
            'moments' => ['r1' => [1500, 9000]],
        ]))->assertOk()->assertJsonPath('version', 1);

        $this->getJson($url)->assertOk()
            ->assertJsonPath('cards.0.front.r', 110.5)
            ->assertJsonPath('exams.0.title', 'UTS')
            ->assertJsonPath('moments.r1', [1500, 9000]);
        $this->getJson('/api/v1/notebooks')->assertJsonPath('data.0.study_version', 1);
        $this->getJson("/api/v1/notebooks/{$nb->id}")->assertJsonPath('data.study_version', 1);

        // A viewer has their own, still empty, data.
        $this->as($friend)->getJson($url)->assertOk()->assertJsonPath('version', 0)->assertJsonPath('cards', []);
        $this->putJson($url, $this->study(['cards' => [$this->card('teman')]]))->assertOk();
        $this->as($owner)->getJson($url)->assertJsonPath('cards.0.id', 'k1')->assertJsonCount(1, 'cards');
    }

    public function test_saving_against_an_old_version_returns_the_current_data(): void
    {
        $nb = $this->notebookOf($this->user());
        $url = "/api/v1/notebooks/{$nb->id}/study";
        $this->putJson($url, $this->study(['cards' => [$this->card('dari-hp')]]))->assertOk();

        $this->putJson($url, $this->study(['cards' => [$this->card('dari-tablet')]]))
            ->assertConflict()
            ->assertJsonPath('code', 'study_conflict')
            ->assertJsonPath('version', 1)
            ->assertJsonPath('cards.0.id', 'dari-hp');

        $this->putJson($url, $this->study(['base_version' => 1, 'cards' => [$this->card('dari-hp'), $this->card('dari-tablet')]]))
            ->assertOk()->assertJsonPath('version', 2);
    }

    public function test_bad_study_data_is_rejected(): void
    {
        $nb = $this->notebookOf($this->user());
        $url = "/api/v1/notebooks/{$nb->id}/study";
        $flat = $this->card();
        $flat['back']['r'] = 5;

        $this->putJson($url, $this->study(['cards' => [$flat]]))->assertUnprocessable()->assertJsonValidationErrors('cards');
        $this->putJson($url, $this->study(['cards' => ['x']]))->assertUnprocessable()->assertJsonValidationErrors('cards');
        $this->putJson($url, $this->study(['exams' => [['title' => 'UAS', 'date' => '10/01/2027']]]))->assertUnprocessable();
        $this->putJson($url, $this->study(['moments' => ['r1' => [-1]]]))->assertUnprocessable()->assertJsonValidationErrors('moments');
        $this->getJson($url)->assertJsonPath('version', 0);
    }

    public function test_outsiders_cannot_reach_study_data(): void
    {
        $nb = $this->notebookOf($this->user());

        $this->as($this->user())->getJson("/api/v1/notebooks/{$nb->id}/study")->assertNotFound();
        $this->putJson("/api/v1/notebooks/{$nb->id}/study", $this->study())->assertNotFound();
    }
}
