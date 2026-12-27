<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Events\NotebookChanged;
use App\Events\UserNotified;
use App\Models\Notebook;
use Illuminate\Support\Facades\Event;
use Tests\TestCase;

class NotebookTest extends TestCase
{
    public function test_create_notebook_makes_owner_and_first_page(): void
    {
        $user = $this->user();
        $res = $this->as($user)->postJson('/api/v1/notebooks', [
            'title' => 'Fisika', 'paper' => ['size' => 'A4', 'pattern' => 'LINED', 'color' => 'CREAM'], 'pages' => 3,
        ])->assertCreated()
            ->assertJsonPath('data.title', 'Fisika')
            ->assertJsonPath('data.role', 'owner')
            ->assertJsonPath('data.paper.pattern', 'LINED')
            ->assertJsonPath('data.pages_count', 3)
            ->assertJsonPath('data.head_seq', 0);

        $this->assertSame(26, strlen($res->json('data.id')));
        $this->assertSame('owner', $this->roleOf(Notebook::find($res->json('data.id')), $user));
    }

    public function test_create_is_idempotent_with_client_ref(): void
    {
        $user = $this->user();
        $a = $this->as($user)->postJson('/api/v1/notebooks', ['title' => 'Offline', 'client_ref' => 'local-1'])->assertCreated();
        $b = $this->postJson('/api/v1/notebooks', ['title' => 'Offline', 'client_ref' => 'local-1'])->assertOk();
        $this->assertSame($a->json('data.id'), $b->json('data.id'));
        $this->assertSame(1, Notebook::count());
    }

    public function test_a_trashed_notebook_can_be_uploaded_again_as_a_new_one(): void
    {
        $user = $this->user();
        $payload = ['title' => 'Offline', 'client_ref' => 'local-1'];
        $old = $this->as($user)->postJson('/api/v1/notebooks', $payload)->assertCreated()->json('data.id');
        $this->deleteJson("/api/v1/notebooks/{$old}")->assertOk();

        $new = $this->postJson('/api/v1/notebooks', $payload)->assertCreated()->json('data.id');
        $this->assertNotSame($old, $new);

        $this->postJson("/api/v1/notebooks-trash/{$old}/restore")->assertOk();
        $this->assertSame($new, $this->postJson('/api/v1/notebooks', $payload)->assertOk()->json('data.id'));
    }

    public function test_list_shows_own_and_shared_with_role_and_scope_and_search(): void
    {
        $me = $this->user();
        $friend = $this->user();
        $this->notebookOf($me, ['title' => 'Catatan Biologi']);
        $shared = $this->notebookOf($friend, ['title' => 'Kimia Bersama']);
        $this->notebookOf($friend, ['title' => 'Rahasia']);
        $this->share($shared, $me, Role::Viewer);

        $all = $this->as($me)->getJson('/api/v1/notebooks')->assertOk()->json('data');
        $this->assertEqualsCanonicalizing(['Catatan Biologi', 'Kimia Bersama'], array_column($all, 'title'));
        $roles = array_column($all, 'role', 'title');
        $this->assertSame('viewer', $roles['Kimia Bersama']);
        $this->assertSame('owner', $roles['Catatan Biologi']);

        $this->assertSame(['Kimia Bersama'], array_column($this->getJson('/api/v1/notebooks?scope=shared')->json('data'), 'title'));
        $this->assertSame(['Catatan Biologi'], array_column($this->getJson('/api/v1/notebooks?scope=owned')->json('data'), 'title'));
        $this->assertSame(['Catatan Biologi'], array_column($this->getJson('/api/v1/notebooks?q=bio')->json('data'), 'title'));
    }

    public function test_list_uses_cursor_pagination(): void
    {
        $me = $this->user();
        foreach (range(1, 5) as $i) {
            $this->notebookOf($me, ['title' => "Buku $i"]);
        }
        $page1 = $this->as($me)->getJson('/api/v1/notebooks?per_page=2')->assertOk();
        $this->assertCount(2, $page1->json('data'));
        $cursor = $page1->json('meta.next_cursor');
        $this->assertNotNull($cursor);
        $page2 = $this->getJson('/api/v1/notebooks?per_page=2&cursor='.$cursor)->assertOk();
        $this->assertEmpty(array_intersect(array_column($page1->json('data'), 'id'), array_column($page2->json('data'), 'id')));
    }

    public function test_non_member_gets_404_everywhere(): void
    {
        $owner = $this->user();
        $stranger = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);

        $this->as($stranger);
        $this->getJson("/api/v1/notebooks/{$nb->id}")->assertNotFound();
        $this->getJson("/api/v1/notebooks/{$nb->id}/sync")->assertNotFound();
        $this->getJson("/api/v1/notebooks/{$nb->id}/ops")->assertNotFound();
        $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page)]])->assertNotFound();
        $this->patchJson("/api/v1/notebooks/{$nb->id}", ['title' => 'x', 'version' => 1])->assertNotFound();
        $this->deleteJson("/api/v1/notebooks/{$nb->id}")->assertNotFound();
        $this->getJson("/api/v1/notebooks/{$nb->id}/members")->assertNotFound();
    }

    public function test_viewer_can_read_but_not_write(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $viewer, Role::Viewer);

        $this->as($viewer);
        $this->getJson("/api/v1/notebooks/{$nb->id}")->assertOk()->assertJsonPath('data.role', 'viewer');
        $this->getJson("/api/v1/notebooks/{$nb->id}/sync")->assertOk();
        $this->patchJson("/api/v1/notebooks/{$nb->id}", ['title' => 'x', 'version' => 1])->assertForbidden();
        $this->postJson("/api/v1/notebooks/{$nb->id}/pages")->assertForbidden();
        $this->deleteJson("/api/v1/notebooks/{$nb->id}")->assertForbidden();
    }

    public function test_update_uses_optimistic_version(): void
    {
        $owner = $this->user();
        $editor = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $editor, Role::Editor);

        $this->as($editor)->patchJson("/api/v1/notebooks/{$nb->id}", ['title' => 'Judul A', 'version' => 1])
            ->assertOk()->assertJsonPath('data.title', 'Judul A')->assertJsonPath('data.version', 2);

        $this->as($owner)->patchJson("/api/v1/notebooks/{$nb->id}", ['title' => 'Judul B', 'version' => 1])
            ->assertStatus(409)->assertJsonPath('code', 'version_conflict')->assertJsonPath('current.title', 'Judul A');

        $this->patchJson("/api/v1/notebooks/{$nb->id}", ['paper' => ['pattern' => 'DOT'], 'version' => 2])
            ->assertOk()->assertJsonPath('data.paper.pattern', 'DOT')->assertJsonPath('data.title', 'Judul A');

        Event::assertDispatched(NotebookChanged::class, fn ($e) => $e->kind === 'notebook.updated' && $e->notebookId === $nb->id);
    }

    public function test_sync_returns_everything_and_supports_etag(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner, ['pages' => 2]);

        $res = $this->as($owner)->getJson("/api/v1/notebooks/{$nb->id}/sync")->assertOk()
            ->assertJsonStructure(['notebook' => ['id', 'title', 'role'], 'pages' => [['id', 'position', 'snapshot']], 'members', 'recordings', 'head_seq', 'replay_from_seq']);
        $this->assertCount(2, $res->json('pages'));
        $etag = $res->headers->get('ETag');
        $this->assertNotEmpty($etag);

        $this->getJson("/api/v1/notebooks/{$nb->id}/sync", ['If-None-Match' => $etag])->assertStatus(304);

        $this->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $this->firstPageId($nb))]])->assertCreated();
        $this->getJson("/api/v1/notebooks/{$nb->id}/sync", ['If-None-Match' => $etag])->assertOk()->assertJsonPath('head_seq', 1);
    }

    public function test_shelf_is_personal_and_keeps_the_newest_change(): void
    {
        $owner = $this->user();
        $viewer = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $viewer, Role::Viewer);
        $url = "/api/v1/notebooks/{$nb->id}/shelf";

        $this->as($viewer)->putJson($url, ['favorite' => true, 'folder' => 'Semester 3', 'tags' => ['uts', 'uts', 'kalkulus'], 'updated_at' => 2000])
            ->assertOk()->assertJsonPath('shelf.tags', ['uts', 'kalkulus']);
        // An older change from another device does not overwrite a newer one.
        $this->putJson($url, ['favorite' => false, 'folder' => null, 'tags' => [], 'updated_at' => 1000])
            ->assertOk()->assertJsonPath('shelf.favorite', true);

        $this->getJson("/api/v1/notebooks/{$nb->id}")->assertJsonPath('data.shelf.folder', 'Semester 3');
        $this->getJson('/api/v1/notebooks')->assertJsonPath('data.0.shelf.favorite', true);
        $this->as($owner)->getJson("/api/v1/notebooks/{$nb->id}")->assertJsonPath('data.shelf', null);
        $this->putJson($url, ['favorite' => true, 'folder' => '', 'tags' => ['x'], 'updated_at' => 1])->assertOk();
        $this->as($viewer)->getJson('/api/v1/notebooks')->assertJsonPath('data.0.shelf.folder', 'Semester 3');
    }

    public function test_shelf_cover_is_kept_when_an_older_app_does_not_send_it(): void
    {
        $user = $this->user();
        $url = "/api/v1/notebooks/{$this->notebookOf($user)->id}/shelf";
        $shelf = ['favorite' => true, 'folder' => 'Kerja / Klien A', 'tags' => []];

        $this->as($user)->putJson($url, [...$shelf, 'updated_at' => 1])->assertOk()->assertJsonPath('shelf.cover', '');
        $this->putJson($url, [...$shelf, 'cover' => '2e6f6c:BAND', 'updated_at' => 2])
            ->assertOk()->assertJsonPath('shelf.cover', '2e6f6c:BAND');
        $this->putJson($url, [...$shelf, 'updated_at' => 3])
            ->assertOk()->assertJsonPath('shelf.cover', '2e6f6c:BAND')->assertJsonPath('shelf.folder', 'Kerja / Klien A');
        $this->putJson($url, [...$shelf, 'cover' => str_repeat('x', 41), 'updated_at' => 4])->assertUnprocessable();
    }

    public function test_trash_restore_and_permanent_delete(): void
    {
        $owner = $this->user();
        $member = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $member, Role::Editor);

        $this->as($owner)->deleteJson("/api/v1/notebooks/{$nb->id}")->assertOk();
        Event::assertDispatched(UserNotified::class, fn ($e) => $e->userId === $member->id && $e->kind === 'notebook.deleted');
        $this->getJson("/api/v1/notebooks/{$nb->id}")->assertNotFound();
        $this->assertSame([$nb->id], array_column($this->getJson('/api/v1/notebooks-trash')->json('data'), 'id'));

        $this->as($member)->postJson("/api/v1/notebooks-trash/{$nb->id}/restore")->assertNotFound();
        $this->as($owner)->postJson("/api/v1/notebooks-trash/{$nb->id}/restore")->assertOk();
        $this->getJson("/api/v1/notebooks/{$nb->id}")->assertOk();

        $this->deleteJson("/api/v1/notebooks/{$nb->id}")->assertOk();
        $this->deleteJson("/api/v1/notebooks-trash/{$nb->id}")->assertOk();
        $this->assertDatabaseMissing('notebooks', ['id' => $nb->id]);
        $this->assertDatabaseMissing('notebook_members', ['notebook_id' => $nb->id]);
    }

    public function test_leave_and_owner_cannot_leave(): void
    {
        $owner = $this->user();
        $member = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $member, Role::Editor);

        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/leave")->assertUnprocessable();
        $this->as($member)->postJson("/api/v1/notebooks/{$nb->id}/leave")->assertOk();
        $this->assertNull($this->roleOf($nb, $member));
        $this->getJson("/api/v1/notebooks/{$nb->id}")->assertNotFound();
    }

    public function test_transfer_ownership(): void
    {
        $owner = $this->user();
        $member = $this->user();
        $stranger = $this->user();
        $nb = $this->notebookOf($owner);
        $this->share($nb, $member, Role::Viewer);

        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/transfer", ['user_id' => $stranger->id])->assertNotFound();
        $this->postJson("/api/v1/notebooks/{$nb->id}/transfer", ['user_id' => $member->id])->assertOk()
            ->assertJsonPath('data.owner.id', $member->id);

        $this->assertSame('owner', $this->roleOf($nb, $member));
        $this->assertSame('editor', $this->roleOf($nb, $owner));
        $this->deleteJson("/api/v1/notebooks/{$nb->id}")->assertForbidden();
    }

    public function test_seen_cursor_never_goes_back_or_beyond_head(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $page = $this->firstPageId($nb);
        $this->as($owner)->postJson("/api/v1/notebooks/{$nb->id}/ops", ['ops' => [$this->op(pageId: $page), $this->op(pageId: $page)]]);

        $this->postJson("/api/v1/notebooks/{$nb->id}/seen", ['seq' => 99])->assertOk()->assertJsonPath('last_seen_seq', 2);
        $this->postJson("/api/v1/notebooks/{$nb->id}/seen", ['seq' => 1])->assertOk();
        $this->assertSame(2, (int) $nb->members()->where('user_id', $owner->id)->value('last_seen_seq'));
    }

    public function test_activity_log_records_changes(): void
    {
        $owner = $this->user();
        $nb = $this->notebookOf($owner);
        $this->as($owner)->patchJson("/api/v1/notebooks/{$nb->id}", ['title' => 'Baru', 'version' => 1]);
        $this->postJson("/api/v1/notebooks/{$nb->id}/pages");

        $actions = array_column($this->getJson("/api/v1/notebooks/{$nb->id}/activity")->assertOk()->json('data'), 'action');
        $this->assertSame(['page.created', 'notebook.updated', 'notebook.created'], $actions);
    }
}
