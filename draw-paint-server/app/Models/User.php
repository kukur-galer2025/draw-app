<?php

namespace App\Models;

use Database\Factories\UserFactory;
use Illuminate\Database\Eloquent\Factories\HasFactory;
use Illuminate\Database\Eloquent\Relations\BelongsToMany;
use Illuminate\Database\Eloquent\Relations\HasMany;
use Illuminate\Foundation\Auth\User as Authenticatable;
use Illuminate\Notifications\Notifiable;
use Laravel\Sanctum\HasApiTokens;

class User extends Authenticatable
{
    /** @use HasFactory<UserFactory> */
    use HasApiTokens, HasFactory, Notifiable;

    protected $fillable = ['name', 'email', 'password', 'color', 'google_id', 'avatar_url'];

    protected $hidden = ['password', 'remember_token', 'google_id'];

    protected function casts(): array
    {
        return [
            'email_verified_at' => 'datetime',
            'password' => 'hashed',
            'open_tabs' => 'array',
            'open_tabs_updated_at' => 'integer',
        ];
    }

    public function paperTemplates(): HasMany
    {
        return $this->hasMany(PaperTemplate::class);
    }

    public function ownedNotebooks(): HasMany
    {
        return $this->hasMany(Notebook::class, 'owner_id');
    }

    public function notebooks(): BelongsToMany
    {
        return $this->belongsToMany(Notebook::class, 'notebook_members')
            ->using(NotebookMember::class)
            ->withPivot(['role', 'last_seen_seq', 'last_active_at'])
            ->withTimestamps();
    }

    /** Stable colour for cursors and presence when the user has not picked one. */
    public function displayColor(): string
    {
        if ($this->color) {
            return $this->color;
        }
        $palette = ['#E53935', '#8E24AA', '#3949AB', '#039BE5', '#00897B', '#7CB342', '#FDD835', '#FB8C00', '#6D4C41', '#D81B60'];

        return $palette[$this->id % count($palette)];
    }
}
