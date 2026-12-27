<?php

namespace App\Http\Resources;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

/** Public profile. The e-mail address is only included for the user themselves. */
class UserResource extends JsonResource
{
    public function toArray(Request $request): array
    {
        $self = $request->user()?->getKey() === $this->resource->getKey();

        return [
            'id' => $this->id,
            'name' => $this->name,
            'color' => $this->displayColor(),
            'avatar_url' => $this->avatar_url,
            'email' => $this->when($self, $this->email),
            'has_google' => $this->when($self, $this->google_id !== null),
            'has_password' => $this->when($self, $this->password !== null),
            'created_at' => $this->when($self, $this->created_at?->toIso8601String()),
            'open_tabs' => $this->when($self, fn () => $this->open_tabs ?? []),
            'open_tabs_updated_at' => $this->when($self, fn () => (int) $this->open_tabs_updated_at),
        ];
    }
}
