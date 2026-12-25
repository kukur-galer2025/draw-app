<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Events\UserNotified;
use App\Models\Alert;
use App\Models\Comment;
use App\Models\Notebook;
use App\Models\User;
use Illuminate\Support\Facades\Event;
use Tests\TestCase;

class AlertTest extends TestCase
{
    private User $owner;

    private User $sinta;

    private User $dewi;

    private Notebook $nb;

    protected function setUp(): void
    {
        parent::setUp();
        $this->owner = $this->user(['name' => 'Rizky']);
        $this->sinta = $this->user(['name' => 'Sinta']);
        $this->dewi = $this->user(['name' => 'Sinta Dewi']);
        $this->nb = $this->notebookOf($this->owner);
        $this->share($this->nb, $this->sinta, Role::Editor);
        $this->share($this->nb, $this->dewi, Role::Viewer);
    }

    private function comment(User $by, string $body, ?string $parent = null): string
    {
        return $this->as($by)->postJson("/api/v1/notebooks/{$this->nb->id}/comments", $parent
            ? ['parent_id' => $parent, 'body' => $body]
            : ['page_id' => $this->firstPageId($this->nb), 'x' => 1, 'y' => 1, 'body' => $body])->assertCreated()->json('data.id');
    }

    /** @return array<int, string> kind per alert, newest first */
    private function kinds(User $user): array
    {
        return array_column($this->as($user)->getJson('/api/v1/alerts')->assertOk()->json('data'), 'kind');
    }

    public function test_new_question_reaches_every_other_member(): void
    {
        $this->comment($this->sinta, 'Ini dari mana?');

        $this->assertSame([], $this->kinds($this->sinta));
        $this->assertSame(['comment'], $this->kinds($this->owner));
        $this->as($this->dewi)->getJson('/api/v1/alerts')->assertJsonPath('unread', 1)
            ->assertJsonPath('data.0.user.name', 'Sinta')
            ->assertJsonPath('data.0.notebook.title', $this->nb->title)
            ->assertJsonPath('data.0.read', false);
        Event::assertDispatched(UserNotified::class, fn ($e) => $e->kind === 'alert' && $e->userId === $this->owner->id);
    }

    public function test_reply_reaches_only_people_in_the_thread_and_those_mentioned(): void
    {
        $root = $this->comment($this->sinta, 'Ini dari mana?');
        Alert::query()->delete();

        $this->comment($this->owner, 'Dari bab 2', $root);
        $this->assertSame(['reply'], $this->kinds($this->sinta));
        $this->assertSame([], $this->kinds($this->dewi));

        $this->comment($this->owner, 'Coba tanya @sinta dewi.', $root);
        $this->assertSame(['mention'], $this->kinds($this->dewi));
        // The longer name wins: Sinta gets a reply alert, not a mention.
        $this->assertSame(['reply', 'reply'], $this->kinds($this->sinta));
    }

    public function test_mentions_are_returned_and_ignore_email_addresses_and_strangers(): void
    {
        $stranger = $this->user(['name' => 'Budi']);
        $id = $this->comment($this->owner, 'Kirim ke a@sinta.id atau @Budi, lalu @Rizky cek (@Sinta)');

        $this->getJson("/api/v1/notebooks/{$this->nb->id}/comments")
            ->assertJsonPath('data.0.id', $id)
            ->assertJsonPath('data.0.mentions', [['id' => $this->sinta->id, 'name' => 'Sinta']]);
        $this->assertSame([], $this->kinds($stranger));
    }

    public function test_mention_added_by_editing_alerts_once(): void
    {
        $id = $this->comment($this->owner, 'Cek ini');
        $url = "/api/v1/notebooks/{$this->nb->id}/comments/{$id}";
        $this->as($this->owner)->patchJson($url, ['body' => 'Cek ini @Sinta'])->assertOk()->assertJsonPath('data.mentions.0.name', 'Sinta');
        $this->assertSame(['mention'], $this->kinds($this->sinta));

        $this->as($this->sinta)->postJson('/api/v1/alerts/read', ['all' => true])->assertOk()->assertJsonPath('unread', 0);
        $this->as($this->owner)->patchJson($url, ['body' => 'Cek ini ya @Sinta'])->assertOk();
        $this->as($this->sinta)->getJson('/api/v1/alerts?unread=1')->assertJsonCount(0, 'data');
    }

    public function test_reading_a_thread_and_polling_after_the_last_seen_alert(): void
    {
        $a = $this->comment($this->owner, 'Satu');
        $this->travel(1)->seconds();
        $this->comment($this->owner, 'Balasan sendiri', $a);
        $this->comment($this->owner, 'Dua');

        $list = $this->as($this->sinta)->getJson('/api/v1/alerts')->assertJsonCount(2, 'data')->assertJsonPath('unread', 2)->json('data');
        $this->getJson('/api/v1/alerts?after='.$list[1]['id'])->assertJsonCount(1, 'data')->assertJsonPath('data.0.body', 'Dua');
        $this->getJson('/api/v1/alerts?after='.$list[0]['id'])->assertJsonCount(0, 'data');

        $this->postJson('/api/v1/alerts/read', ['thread_id' => $a])->assertOk()->assertJsonPath('unread', 1);
        $this->postJson('/api/v1/alerts/read', ['ids' => [$list[0]['id']]])->assertOk()->assertJsonPath('unread', 0);
        $this->postJson('/api/v1/alerts/read', [])->assertUnprocessable();
        // Someone else's alerts stay unread.
        $this->as($this->dewi)->getJson('/api/v1/alerts')->assertJsonPath('unread', 2);
    }

    public function test_alerts_disappear_with_the_comment_the_membership_or_the_notebook(): void
    {
        $id = $this->comment($this->owner, 'Hapus nanti');
        $this->as($this->owner)->deleteJson("/api/v1/notebooks/{$this->nb->id}/comments/{$id}")->assertOk();
        $this->assertSame([], $this->kinds($this->sinta));

        $this->comment($this->owner, 'Lagi');
        $this->as($this->sinta)->postJson("/api/v1/notebooks/{$this->nb->id}/leave")->assertOk();
        $this->assertSame([], $this->kinds($this->sinta));

        $this->nb->delete();
        $this->assertSame([], $this->kinds($this->dewi));
        $this->assertSame(1, Comment::count());
    }
}
