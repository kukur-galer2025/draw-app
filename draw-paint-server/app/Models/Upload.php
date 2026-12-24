<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Concerns\HasUlids;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class Upload extends Model
{
    use HasUlids;

    protected $guarded = ['id'];

    protected function casts(): array
    {
        return [
            'meta' => 'array',
            'size' => 'integer',
            'chunk_size' => 'integer',
            'chunk_count' => 'integer',
            'completed_at' => 'datetime',
        ];
    }

    public function notebook(): BelongsTo
    {
        return $this->belongsTo(Notebook::class);
    }

    public function chunkDir(): string
    {
        return 'uploads/'.$this->getKey();
    }

    public function chunkPath(int $index): string
    {
        return $this->chunkDir().'/'.str_pad((string) $index, 6, '0', STR_PAD_LEFT);
    }

    public function expectedChunkSize(int $index): int
    {
        if ($index < $this->chunk_count - 1) {
            return $this->chunk_size;
        }

        return $this->size - $this->chunk_size * ($this->chunk_count - 1);
    }
}
