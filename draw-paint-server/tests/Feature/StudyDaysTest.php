<?php

namespace Tests\Feature;

use Tests\TestCase;

class StudyDaysTest extends TestCase
{
    public function test_each_device_keeps_its_own_days(): void
    {
        $user = $this->user();
        $this->as($user)->getJson('/api/v1/me/study-days')->assertOk()->assertContent('{"devices":{}}');
        $this->putJson('/api/v1/me/study-days', ['device' => 'hp-000001', 'days' => ['2026-12-24' => [10, 8], '2026-12-25' => [3, 3]]])->assertOk();
        $this->putJson('/api/v1/me/study-days', ['device' => 'tablet-01', 'days' => ['2026-12-25' => [5, 1]]])
            ->assertOk()->assertJsonPath('devices.hp-000001.2026-12-25', [3, 3])->assertJsonPath('devices.tablet-01.2026-12-25', [5, 1]);
        // A device replaces only its own numbers.
        $this->putJson('/api/v1/me/study-days', ['device' => 'hp-000001', 'days' => ['2026-12-25' => [4, 3]]])
            ->assertJsonPath('devices.hp-000001', ['2026-12-25' => [4, 3]])->assertJsonPath('devices.tablet-01.2026-12-25', [5, 1]);

        $this->as($this->user())->getJson('/api/v1/me/study-days')->assertContent('{"devices":{}}');
    }

    public function test_focus_minutes_are_optional(): void
    {
        $this->as($this->user());
        $this->putJson('/api/v1/me/study-days', ['device' => 'hp-000001', 'days' => ['2026-12-24' => [0, 0, 50], '2026-12-25' => [3, 2]]])
            ->assertOk()->assertJsonPath('devices.hp-000001', ['2026-12-24' => [0, 0, 50], '2026-12-25' => [3, 2]]);
    }

    public function test_invalid_numbers_are_rejected_and_old_devices_make_room(): void
    {
        $this->as($this->user());
        foreach ([['2026-12-25' => [1, 2]], ['kemarin' => [2, 1]], ['2026-12-25' => [2]], ['2026-12-25' => ['2', '1']], ['2026-12-25' => [2, -1]], ['2026-12-25' => [2, 1, -5]], ['2026-12-25' => [2, 1, 1441]], ['2026-12-25' => [2, 1, 5, 5]]] as $days) {
            $this->putJson('/api/v1/me/study-days', ['device' => 'hp-000001', 'days' => $days])->assertUnprocessable();
        }
        $this->putJson('/api/v1/me/study-days', ['device' => 'x', 'days' => []])->assertUnprocessable();

        foreach (range(1, 21) as $i) {
            $this->travel(1)->minutes();
            $this->putJson('/api/v1/me/study-days', ['device' => sprintf('device-%03d', $i), 'days' => []])->assertOk();
        }
        $devices = $this->getJson('/api/v1/me/study-days')->json('devices');
        $this->assertCount(20, $devices);
        $this->assertArrayNotHasKey('device-001', $devices);
    }
}
