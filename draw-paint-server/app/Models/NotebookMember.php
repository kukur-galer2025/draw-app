<?php

namespace App\Models;

use App\Enums\Role;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\Pivot;

class NotebookMember extends Pivot
{
    protected $table = 'notebook_members';

    public $incrementing = true;

    protected $guarded = ['id'];

    protected function casts(): array
    {
        return [
            'role' => Role::class,
            'last_seen_seq' => 'integer',
            'last_active_at' => 'datetime',
            'shelf' => 'array',
            'tapes' => 'array',
            'tapes_updated_at' => 'integer',
            'study' => 'array',
            'study_version' => 'integer',
        ];
    }

    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }

    public function notebook(): BelongsTo
    {
        return $this->belongsTo(Notebook::class);
    }
}
