<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Events\NotebookChanged;
use App\Events\UserNotified;
use App\Models\Invite;
use Illuminate\Support\Facades\Event;
use Tests\TestCase;

class MemberInviteTest extends TestCase
{
    private function invite($nb, array $body = ['role' => 'editor'])
    {
        return $this->postJson("/api/v1/notebooks/{$nb->id}/invites", $body);
    }

    public function test_owner_creates_invite_with_link_shown_once(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);

        $res = $this->as($owner)->invite($nb, ['role' => 'viewer', 'expires_in_days' => 3, 'max_uses' => 5])->assertCreated();
        $token = $res->json('data.token');
        $this->assertSame(32, strlen($token));
        $this->assertSame("https://draw.amania.id/i/{$token}", $res->json('data.url'));
        $this->assertSame("drawpaint://invite/{$token}", $res->json('data.app_url'));
        $this->assertSame('active', $res->json('data.status'));

        // Only the hash is stored, and the list never shows the token again.
        $this->assertDatabaseMissing('invites', ['token_hash' => $token]);
        $listed = $this->getJson("/api/v1/notebooks/{$nb->id}/invites")->assertOk()->json('data.0');
        $this->assertArrayNotHasKey('token', $listed);
        $this->assertSame(substr($token, 0, 4), $listed['token_hint']);
    }

    public function test_owner_sees_every_link_with_its_status(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $first = $this->as($owner)->invite($nb)->json('data.id');
        $this->invite($nb, ['role' => 'viewer'])->assertCreated();
        $this->deleteJson("/api/v1/notebooks/{$nb->id}/invites/{$first}")->assertOk();

        $listed = $this->getJson("/api/v1/notebooks/{$nb->id}/invites")->assertOk()->assertJsonCount(2, 'data')->json('data');
        $this->assertSame(['editor' => 'revoked', 'viewer' => 'active'], collect($listed)->pluck('status', 'role')->sortKeys()->all());
    }

    public function test_only_owner_manages_invites_and_owner_role_cannot_be_invited(): void
    {
        $owner = $this->user();
        $editor = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $editor, Role::Editor);

        $this->as($editor)->invite($nb)->assertForbidden();
        $this->getJson("/api/v1/notebooks/{$nb->id}/invites")->assertForbidden();
        $this->as($owner)->invite($nb, ['role' => 'owner'])->assertUnprocessable();
    }

    public function test_public_preview_and_accept(): void
    {
        $owner = $this->user(['name' => 'Bu Dosen']);
        $student = $this->user();
        $nb = $this->notebookOf($owner, ['title' => 'Kalkulus 2']);
        $token = $this->as($owner)->invite($nb)->json('data.token');

        $this->app['auth']->forgetGuards();
        $this->getJson("/api/v1/invites/{$token}")->assertOk()
            ->assertJsonPath('status', 'active')->assertJsonPath('role', 'editor')
            ->assertJsonPath('notebook.title', 'Kalkulus 2')->assertJsonPath('notebook.owner_name', 'Bu Dosen');
        $this->getJson('/api/v1/invites/tidakada')->assertNotFound();
        $this->postJson("/api/v1/invites/{$token}/accept")->assertUnauthorized();

        $this->as($student)->postJson("/api/v1/invites/{$token}/accept")->assertCreated()
            ->assertJsonPath('joined', true)->assertJsonPath('role', 'editor')->assertJsonPath('notebook.id', $nb->id);
        $this->assertSame('editor', $this->roleOf($nb, $student));
        Event::assertDispatched(NotebookChanged::class, fn ($e) => $e->kind === 'member.joined' && $e->data['user_id'] === $student->id);

        // Accepting again changes nothing and uses no extra slot.
        $this->postJson("/api/v1/invites/{$token}/accept")->assertOk()->assertJsonPath('joined', false);
        $this->assertSame(1, Invite::first()->uses);
    }

    public function test_invite_upgrades_viewer_but_never_downgrades(): void
    {
        $owner = $this->user();
        $member = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $member, Role::Viewer);
        $editLink = $this->as($owner)->invite($nb, ['role' => 'editor'])->json('data.token');
        $viewLink = $this->invite($nb, ['role' => 'viewer'])->json('data.token');

        $this->as($member)->postJson("/api/v1/invites/{$editLink}/accept")->assertCreated();
        $this->assertSame('editor', $this->roleOf($nb, $member));
        $this->postJson("/api/v1/invites/{$viewLink}/accept")->assertOk()->assertJsonPath('role', 'editor');
        $this->assertSame('editor', $this->roleOf($nb, $member));

        $ownerLink = $this->as($owner)->invite($nb)->json('data.token');
        $this->postJson("/api/v1/invites/{$ownerLink}/accept")->assertOk()->assertJsonPath('role', 'owner');
    }

    public function test_expired_used_up_and_revoked_invites_are_refused(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);

        $expired = $this->as($owner)->invite($nb, ['role' => 'editor', 'expires_in_days' => 1])->json('data.token');
        $once = $this->invite($nb, ['role' => 'editor', 'max_uses' => 1])->json('data.token');
        $revokedRes = $this->invite($nb, ['role' => 'editor'])->json('data');
        $this->deleteJson("/api/v1/notebooks/{$nb->id}/invites/{$revokedRes['id']}")->assertOk();

        $this->as($this->user())->postJson("/api/v1/invites/{$once}/accept")->assertCreated();
        $this->as($this->user())->postJson("/api/v1/invites/{$once}/accept")->assertStatus(410);
        $this->postJson("/api/v1/invites/{$revokedRes['token']}/accept")->assertStatus(410);

        $this->travel(2)->days();
        $this->postJson("/api/v1/invites/{$expired}/accept")->assertStatus(410);
        $this->getJson("/api/v1/invites/{$expired}")->assertOk()->assertJsonPath('status', 'expired');
    }

    public function test_never_expiring_invite(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $token = $this->as($owner)->invite($nb, ['role' => 'viewer', 'expires_in_days' => null])->assertCreated()->json('data.token');
        $this->travel(400)->days();
        $this->as($this->user())->postJson("/api/v1/invites/{$token}/accept")->assertCreated();
    }

    public function test_member_limit_is_enforced(): void
    {
        config(['collab.limits.members_per_notebook' => 2]);
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $token = $this->as($owner)->invite($nb)->json('data.token');

        $this->as($this->user())->postJson("/api/v1/invites/{$token}/accept")->assertCreated();
        $this->as($this->user())->postJson("/api/v1/invites/{$token}/accept")->assertUnprocessable();
    }

    public function test_invite_landing_page_opens_app(): void
    {
        $owner = $this->user(['name' => 'Rina']);
        $nb = $this->notebookOf($owner, ['title' => 'Biologi Sel']);
        $token = $this->as($owner)->invite($nb)->json('data.token');

        $this->get("/i/{$token}")->assertOk()
            ->assertSee('Biologi Sel')->assertSee('Rina')
            ->assertSee("intent://invite/{$token}#Intent;scheme=drawpaint;package=com.drawpaint.app;end", false);
        $this->get('/i/AAAAAAAAAAAAAAAAAAAA')->assertNotFound()->assertSee('tidak ditemukan');
    }

    public function test_owner_changes_roles_and_removes_members(): void
    {
        $owner = $this->user();
        $member = $this->user();
        $editor = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $member, Role::Viewer);
        $this->share($nb, $editor, Role::Editor);

        $members = $this->as($owner)->getJson("/api/v1/notebooks/{$nb->id}/members")->assertOk()->json('data');
        $this->assertCount(3, $members);
        $this->assertArrayNotHasKey('email', $members[1]['user']);

        $this->patchJson("/api/v1/notebooks/{$nb->id}/members/{$member->id}", ['role' => 'editor'])->assertOk()->assertJsonPath('data.role', 'editor');
        $this->patchJson("/api/v1/notebooks/{$nb->id}/members/{$owner->id}", ['role' => 'viewer'])->assertUnprocessable();
        $this->patchJson("/api/v1/notebooks/{$nb->id}/members/{$member->id}", ['role' => 'owner'])->assertUnprocessable();

        $this->as($editor)->deleteJson("/api/v1/notebooks/{$nb->id}/members/{$member->id}")->assertForbidden();
        $this->as($owner)->deleteJson("/api/v1/notebooks/{$nb->id}/members/{$owner->id}")->assertUnprocessable();
        $this->deleteJson("/api/v1/notebooks/{$nb->id}/members/{$member->id}")->assertOk();
        $this->assertNull($this->roleOf($nb, $member));
        $this->deleteJson("/api/v1/notebooks/{$nb->id}/members/{$member->id}")->assertNotFound();

        Event::assertDispatched(UserNotified::class, fn ($e) => $e->userId === $member->id && $e->kind === 'notebook.removed');
        Event::assertDispatched(UserNotified::class, fn ($e) => $e->userId === $member->id && $e->kind === 'notebook.role');
    }
}
