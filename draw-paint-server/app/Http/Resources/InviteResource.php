<?php

namespace App\Http\Resources;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class InviteResource extends JsonResource
{
    /** Plain token, only known right after creation. */
    public ?string $token = null;

    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'role' => $this->role->value,
            'token_hint' => $this->token_hint,
            'status' => $this->problem() ?? 'active',
            'uses' => (int) $this->uses,
            'max_uses' => $this->max_uses,
            'expires_at' => $this->expires_at?->toIso8601String(),
            'revoked_at' => $this->revoked_at?->toIso8601String(),
            'created_by' => $this->created_by,
            'created_at' => $this->created_at?->toIso8601String(),
            'token' => $this->when($this->token !== null, $this->token),
            'url' => $this->when($this->token !== null, fn () => config('collab.public_url').'/i/'.$this->token),
            'app_url' => $this->when($this->token !== null, fn () => config('collab.app_scheme').'://invite/'.$this->token),
        ];
    }
}
