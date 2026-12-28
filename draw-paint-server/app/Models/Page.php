<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Concerns\HasUlids;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Database\Eloquent\Relations\HasMany;
use Illuminate\Database\Eloquent\SoftDeletes;

class Page extends Model
{
    use HasUlids, SoftDeletes;

    protected $guarded = ['id'];

    protected function casts(): array
    {
        return [
            'paper' => 'array',
            'preview' => 'array',
            'text' => 'array',
            'turned' => 'array',
            'position' => 'integer',
            'snapshot_seq' => 'integer',
            'ops_floor' => 'integer',
        ];
    }

    public function notebook(): BelongsTo
    {
        return $this->belongsTo(Notebook::class);
    }

    public function snapshots(): HasMany
    {
        return $this->hasMany(Snapshot::class)->orderByDesc('seq');
    }
}
