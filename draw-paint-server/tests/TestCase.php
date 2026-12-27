<?php

namespace Tests;

use App\Enums\Role;
use App\Events\NotebookChanged;
use App\Events\OpsAppended;
use App\Events\UserNotified;
use App\Models\Notebook;
use App\Models\User;
use Illuminate\Foundation\Testing\RefreshDatabase;
use Illuminate\Foundation\Testing\TestCase as BaseTestCase;
use Illuminate\Support\Facades\Event;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;
use Laravel\Sanctum\Sanctum;

abstract class TestCase extends BaseTestCase
{
    use RefreshDatabase;

    protected function setUp(): void
    {
        parent::setUp();
        // Realtime events are asserted, never sent to a real Reverb server.
        Event::fake([OpsAppended::class, NotebookChanged::class, UserNotified::class]);
        Storage::fake('local');
    }

    protected function user(array $attrs = []): User
    {
        return User::factory()->create($attrs);
    }

    protected function as(User $user): static
    {
        Sanctum::actingAs($user);

        return $this;
    }

    protected function notebookOf(User $owner, array $attrs = []): Notebook
    {
        $this->as($owner);
        $id = $this->postJson('/api/v1/notebooks', array_merge(['title' => 'Kuliah Kalkulus'], $attrs))
            ->assertCreated()->json('data.id');

        return Notebook::findOrFail($id);
    }

    protected function share(Notebook $notebook, User $user, Role $role): void
    {
        $notebook->addMember($user, $role);
    }

    protected function firstPageId(Notebook $notebook): string
    {
        return $notebook->pages()->value('id');
    }

    protected function op(string $type = 'stroke.add', ?string $pageId = null, ?array $payload = null, ?string $id = null): array
    {
        return array_filter([
            'client_op_id' => $id ?? (string) Str::uuid(),
            'type' => $type,
            'page_id' => $pageId,
            'payload' => $payload ?? ['brush' => 'pen', 'color' => '#1D1B20', 'size' => 4.7, 'points' => [[10, 10, 0.5], [20, 25, 0.7]]],
        ], fn ($v) => $v !== null);
    }

    /** Only the named AI services have a key, whatever .env on this machine says. */
    protected function aiKeys(string $gemini = '', string $groq = '', string $openrouter = ''): void
    {
        config(['collab.ai.services.gemini.key' => $gemini, 'collab.ai.services.groq.key' => $groq, 'collab.ai.services.openrouter.key' => $openrouter]);
    }

    protected function roleOf(Notebook $notebook, User $user): ?string
    {
        return $notebook->members()->where('user_id', $user->id)->first()?->role?->value;
    }
}
