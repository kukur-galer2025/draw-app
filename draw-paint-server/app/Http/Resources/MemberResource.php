<?php

namespace App\Http\Resources;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class MemberResource extends JsonResource
{
    public function toArray(Request $request): array
    {
        return [
            'user' => new UserResource($this->user),
            'role' => $this->role->value,
            'last_seen_seq' => (int) $this->last_seen_seq,
            'last_active_at' => $this->last_active_at?->toIso8601String(),
            'joined_at' => $this->created_at?->toIso8601String(),
        ];
    }
}
