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

    private function typed(string $id = 't1', array $attrs = []): array
    {
        return $this->card($id, ['front' => ['page' => 'p1', 'text' => 'Rumus luas lingkaran?'], 'back' => ['page' => 'p1', 'text' => 'L = πr²']] + $attrs);
    }

    public function test_written_cards_survive_an_older_app_that_does_not_know_them(): void
    {
        $nb = $this->notebookOf($this->user());
        $url = "/api/v1/notebooks/{$nb->id}/study";
        $mixed = $this->typed('campur');
        $mixed['back'] = $this->card()['back'];

        $this->putJson($url, $this->study(['cards' => [$this->card()], 'typed' => [$this->typed(), $mixed]]))->assertOk()
            ->assertJsonPath('typed.0.back', ['page' => 'p1', 'text' => 'L = πr²'])
            ->assertJsonPath('typed.1.back.r', 110.5);

        $this->putJson($url, $this->study(['base_version' => 1, 'cards' => []]))->assertOk()
            ->assertJsonCount(0, 'cards')->assertJsonCount(2, 'typed');
        $this->putJson($url, $this->study(['base_version' => 2, 'typed' => []]))->assertOk()->assertJsonCount(0, 'typed');
    }

    public function test_written_cards_are_checked(): void
    {
        $nb = $this->notebookOf($this->user());
        $url = "/api/v1/notebooks/{$nb->id}/study";

        // Older apps read "cards", so text does not belong there.
        $this->putJson($url, $this->study(['cards' => [$this->typed()]]))->assertUnprocessable()->assertJsonValidationErrors('cards');
        foreach (['', str_repeat('a', 2001), 5] as $text) {
            $card = $this->typed();
            $card['back']['text'] = $text;
            $this->putJson($url, $this->study(['typed' => [$card]]))->assertUnprocessable()->assertJsonValidationErrors('cards');
        }
        $this->getJson($url)->assertJsonPath('version', 0)->assertJsonPath('typed', []);
    }

    private function reminder(array $attrs = []): array
    {
        return array_merge([
            'id' => 'i1', 'text' => 'Bayar listrik', 'at' => '2027-01-08T10:00', 'page' => 'p1',
            'l' => 40, 't' => 60.5, 'r' => 300, 'b' => 120, 'repeat' => '', 'done' => false,
        ], $attrs);
    }

    public function test_reminders_and_cleared_questions_survive_an_older_app_that_does_not_know_them(): void
    {
        $nb = $this->notebookOf($this->user());
        $url = "/api/v1/notebooks/{$nb->id}/study";
        $this->getJson($url)->assertOk()->assertJsonPath('reminders', [])->assertJsonPath('cleared', []);

        // A reminder outlives its page and then has none.
        $loose = $this->reminder(['id' => 'i2', 'page' => '', 'repeat' => 'week', 'done' => true, 'from' => '2027-01-01T09:00']);
        $this->putJson($url, $this->study(['reminders' => [$this->reminder(), $loose], 'cleared' => ['s1f-12', 's1f-12', 'p9-1-2-3-4']]))->assertOk()
            ->assertJsonPath('reminders.0.at', '2027-01-08T10:00')
            ->assertJsonPath('reminders.0.t', 60.5)
            ->assertJsonPath('reminders.0.repeat', '')
            ->assertJsonMissingPath('reminders.0.from')
            ->assertJsonPath('reminders.1.from', '2027-01-01T09:00')
            ->assertJsonPath('reminders.1.page', '')
            ->assertJsonPath('reminders.1.repeat', 'week')
            ->assertJsonPath('reminders.1.done', true)
            ->assertJsonPath('cleared', ['s1f-12', 'p9-1-2-3-4']);

        $this->putJson($url, $this->study(['base_version' => 1]))->assertOk()->assertJsonCount(2, 'reminders')->assertJsonCount(2, 'cleared');
        $this->putJson($url, $this->study(['base_version' => 2, 'reminders' => [], 'cleared' => []]))->assertOk()
            ->assertJsonCount(0, 'reminders')->assertJsonCount(0, 'cleared');
    }

    public function test_reminders_are_checked(): void
    {
        $nb = $this->notebookOf($this->user());
        $url = "/api/v1/notebooks/{$nb->id}/study";

        foreach ([['id' => ''], ['text' => ''], ['text' => str_repeat('a', 161)], ['at' => '2027-01-08 10:00'], ['at' => '2027-02-31T10:00'], ['repeat' => 'hour'], ['l' => 'x'], ['from' => 'besok']] as $attrs) {
            $this->putJson($url, $this->study(['reminders' => [$this->reminder($attrs)]]))->assertUnprocessable()->assertJsonValidationErrors('reminders');
        }
        $this->putJson($url, $this->study(['reminders' => ['x']]))->assertUnprocessable()->assertJsonValidationErrors('reminders');
        $this->putJson($url, $this->study(['reminders' => array_fill(0, 201, $this->reminder())]))->assertUnprocessable()->assertJsonValidationErrors('reminders');
        $this->putJson($url, $this->study(['cleared' => [['x']]]))->assertUnprocessable()->assertJsonValidationErrors('cleared');
        $this->getJson($url)->assertJsonPath('version', 0);
    }

    public function test_outsiders_cannot_reach_study_data(): void
    {
        $nb = $this->notebookOf($this->user());

        $this->as($this->user())->getJson("/api/v1/notebooks/{$nb->id}/study")->assertNotFound();
        $this->putJson("/api/v1/notebooks/{$nb->id}/study", $this->study())->assertNotFound();
    }
}
