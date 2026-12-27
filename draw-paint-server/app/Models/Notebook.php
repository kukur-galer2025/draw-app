<?php

namespace App\Models;

use App\Enums\Role;
use Illuminate\Database\Eloquent\Concerns\HasUlids;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\BelongsToMany;
use Illuminate\Database\Eloquent\Relations\HasMany;
use Illuminate\Database\Eloquent\SoftDeletes;

class Notebook extends Model
{
    use HasUlids, SoftDeletes;

    protected $guarded = ['id', 'head_seq'];

    /** @var array<string, Role|null> per-request role cache */
    private array $roleCache = [];

    protected function casts(): array
    {
        return [
            'paper' => 'array',
            'settings' => 'array',
            'head_seq' => 'integer',
            'version' => 'integer',
        ];
    }

    public function owner(): BelongsTo
    {
        return $this->belongsTo(User::class, 'owner_id');
    }

    public function members(): HasMany
    {
        return $this->hasMany(NotebookMember::class);
    }

    public function users(): BelongsToMany
    {
        return $this->belongsToMany(User::class, 'notebook_members')
            ->using(NotebookMember::class)
            ->withPivot(['role', 'last_seen_seq', 'last_active_at'])
            ->withTimestamps();
    }

    public function pages(): HasMany
    {
        return $this->hasMany(Page::class)->orderBy('position');
    }

    public function ops(): HasMany
    {
        return $this->hasMany(Op::class);
    }

    public function assets(): HasMany
    {
        return $this->hasMany(Asset::class);
    }

    public function uploads(): HasMany
    {
        return $this->hasMany(Upload::class);
    }

    public function recordings(): HasMany
    {
        return $this->hasMany(Recording::class);
    }

    public function comments(): HasMany
    {
        return $this->hasMany(Comment::class);
    }

    public function invites(): HasMany
    {
        return $this->hasMany(Invite::class);
    }

    public function events(): HasMany
    {
        return $this->hasMany(NotebookEvent::class);
    }

    public function roleOf(?User $user): ?Role
    {
        if (! $user) {
            return null;
        }
        $key = (string) $user->getKey();
        if (! array_key_exists($key, $this->roleCache)) {
            $role = $this->members()->where('user_id', $user->getKey())->value('role');
            $this->roleCache[$key] = $role instanceof Role ? $role : ($role ? Role::from($role) : null);
        }

        return $this->roleCache[$key];
    }

    /** Seed the role cache, e.g. from a `my_role` subquery in list queries. */
    public function primeRole(User $user, Role|string|null $role): void
    {
        $this->roleCache[(string) $user->getKey()] = $role instanceof Role ? $role : ($role ? Role::from($role) : null);
    }

    public function forgetRoles(): void
    {
        $this->roleCache = [];
    }

    /**
     * The member's own shelf (favorite, folder, tags, cover). Uses the `my_shelf` column when the
     * list query selected it, so listing notebooks costs no extra query per notebook.
     *
     * @return array{favorite?: bool, folder?: string|null, tags?: list<string>, cover?: string, updated_at?: int}|null
     */
    public function shelfOf(?User $user): ?array
    {
        if (! $user) {
            return null;
        }
        $raw = array_key_exists('my_shelf', $this->attributes)
            ? $this->attributes['my_shelf']
            : $this->members()->where('user_id', $user->getKey())->value('shelf');

        return is_string($raw) ? json_decode($raw, true) : $raw;
    }

    /**
     * Version of the member's own study data (0 = never saved). Uses the `my_study_version` column
     * when the list query selected it.
     */
    public function studyVersionOf(?User $user): int
    {
        if (! $user) {
            return 0;
        }

        return (int) (array_key_exists('my_study_version', $this->attributes)
            ? $this->attributes['my_study_version']
            : $this->members()->where('user_id', $user->getKey())->value('study_version'));
    }

    /**
     * When the member last changed their study tapes (0 = never). Uses the `my_tapes_at` column when
     * the list query selected it.
     */
    public function tapesUpdatedAtOf(?User $user): int
    {
        if (! $user) {
            return 0;
        }

        return (int) (array_key_exists('my_tapes_at', $this->attributes)
            ? $this->attributes['my_tapes_at']
            : $this->members()->where('user_id', $user->getKey())->value('tapes_updated_at'));
    }

    public function addMember(User $user, Role $role, ?User $invitedBy = null): NotebookMember
    {
        $this->forgetRoles();

        return $this->members()->updateOrCreate(
            ['user_id' => $user->getKey()],
            ['role' => $role->value, 'invited_by' => $invitedBy?->getKey()],
        );
    }

    /** Name of the presence channel (without the "presence-" prefix). */
    public function channelName(): string
    {
        return 'notebook.'.$this->getKey();
    }
}
