<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Builder;
use Illuminate\Database\Eloquent\Concerns\HasUlids;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

/** Tells one person about one comment. */
class Alert extends Model
{
    use HasUlids;

    public const MENTION = 'mention';

    public const REPLY = 'reply';

    public const COMMENT = 'comment';

    protected $guarded = ['id'];

    protected function casts(): array
    {
        return ['read_at' => 'datetime'];
    }

    public function notebook(): BelongsTo
    {
        return $this->belongsTo(Notebook::class);
    }

    public function comment(): BelongsTo
    {
        return $this->belongsTo(Comment::class);
    }

    /** Alerts the user may still see: not from trashed notebooks or notebooks they left. */
    public function scopeVisibleTo(Builder $query, User $user): void
    {
        $query->where('user_id', $user->id)
            ->whereIn('notebook_id', NotebookMember::select('notebook_id')->where('user_id', $user->id))
            ->whereHas('notebook');
    }
}
