<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Events\NotebookChanged;
use App\Events\OpsAppended;
use App\Events\UserNotified;
use Illuminate\Support\Facades\Broadcast;
use Illuminate\Support\Facades\Event;
use Illuminate\Support\Facades\Exceptions;
use Tests\TestCase;

class RealtimeTest extends TestCase
{
    private function auth(string $channel)
    {
        return $this->postJson('/api/broadcasting/auth', ['socket_id' => '123.456', 'channel_name' => $channel]);
    }

    public function test_member_gets_signed_presence_auth_with_profile(): void
    {
        $owner = $this->user(['name' => 'Prima', 'color' => '#112233']);
        $nb = $this->notebookOf($owner);

        $res = $this->as($owner)->auth("presence-notebook.{$nb->id}")->assertOk();
        $this->assertMatchesRegularExpression('/^[a-f0-9]+:[a-f0-9]{64}$/', $res->json('auth'));
        $data = json_decode($res->json('channel_data'), true);
        $this->assertEquals($owner->id, $data['user_id']);
        $this->assertSame(['id' => $owner->id, 'name' => 'Prima', 'color' => '#112233', 'role' => 'owner'], $data['user_info']);

        // Signature is HMAC-SHA256 of "socket:channel:channel_data" with the app secret.
        [$key, $sig] = explode(':', $res->json('auth'));
        $expected = hash_hmac('sha256', "123.456:presence-notebook.{$nb->id}:".$res->json('channel_data'), config('broadcasting.connections.reverb.secret'));
        $this->assertSame($expected, $sig);
        $this->assertSame(config('broadcasting.connections.reverb.key'), $key);
    }

    public function test_viewer_can_join_and_stranger_cannot(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $viewer, Role::Viewer);

        $this->as($viewer)->auth("presence-notebook.{$nb->id}")->assertOk();
        $this->as($this->user())->auth("presence-notebook.{$nb->id}")->assertForbidden();
        $this->auth('presence-notebook.01JXXXXXXXXXXXXXXXXXXXXXXX')->assertForbidden();
    }

    public function test_user_channel_only_for_self_and_auth_required(): void
    {
        $me = $this->user();
        $other = $this->user();
        $this->as($me)->auth("private-App.Models.User.{$me->id}")->assertOk();
        $this->auth("private-App.Models.User.{$other->id}")->assertForbidden();

        $this->app['auth']->forgetGuards();
        $this->postJson('/api/broadcasting/auth', ['socket_id' => '1.1', 'channel_name' => "private-App.Models.User.{$me->id}"], ['Authorization' => 'Bearer nope'])
            ->assertUnauthorized();
    }

    public function test_events_target_the_notebook_presence_channel(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);

        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page)]]);
        $this->postJson("/api/v1/notebooks/{$nb->id}/pages");

        Event::assertDispatched(OpsAppended::class, fn ($e) => $e->broadcastOn()[0]->name === "presence-notebook.{$nb->id}" && $e->shouldBroadcastNow());
        Event::assertDispatched(NotebookChanged::class, fn ($e) => $e->broadcastOn()[0]->name === "presence-notebook.{$nb->id}" && $e->broadcastAs() === 'notebook.changed');
    }

    public function test_broadcast_can_be_switched_to_queue(): void
    {
        config(['collab.broadcast_now' => false]);
        $e = new OpsAppended('x', 1, 1, 1, []);
        $this->assertFalse($e->shouldBroadcastNow());
        $this->assertSame('broadcasts', $e->broadcastQueue());
    }

    /** The change is already saved by then: a realtime outage must not turn it into an error. */
    public function test_realtime_outage_does_not_fail_the_request(): void
    {
        Exceptions::fake();
        config(['broadcasting.connections.reverb.options.host' => '127.0.0.1', 'broadcasting.connections.reverb.options.port' => 1]);

        Broadcast::purge('reverb');

        Broadcast::queue(new NotebookChanged('x', 'pages.changed'));
        Broadcast::queue(new OpsAppended('x', 1, 1, 1, []));
        Broadcast::queue(new UserNotified(1, 'alert'));

        Exceptions::assertReportedCount(3);
    }
}
