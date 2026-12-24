<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class Op extends Model
{
    public const UPDATED_AT = null;

    protected $guarded = ['id'];

    protected function casts(): array
    {
        return [
            'payload' => 'array',
            'seq' => 'integer',
            'created_at' => 'datetime',
        ];
    }

    public function notebook(): BelongsTo
    {
        return $this->belongsTo(Notebook::class);
    }

    public function toWire(): array
    {
        return [
            'seq' => $this->seq,
            'page_id' => $this->page_id,
            'user_id' => $this->user_id,
            'client_op_id' => $this->client_op_id,
            'type' => $this->type,
            'payload' => $this->payload,
            'at' => $this->created_at?->getTimestampMs(),
        ];
    }
}
