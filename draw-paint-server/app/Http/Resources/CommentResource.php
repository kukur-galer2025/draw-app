<?php

namespace App\Http\Resources;

use App\Models\Comment;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

/** @mixin Comment */
class CommentResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'page_id' => $this->page_id,
            'parent_id' => $this->parent_id,
            'body' => $this->body,
            'mentions' => $this->mentions ?? [],
            'x' => $this->x,
            'y' => $this->y,
            'user' => $this->user ? ['id' => $this->user->id, 'name' => $this->user->name, 'color' => $this->user->displayColor()] : null,
            'resolved_at' => $this->resolved_at?->toIso8601String(),
            'resolved_by' => $this->resolved_by,
            'created_at' => $this->created_at?->toIso8601String(),
            'updated_at' => $this->updated_at?->toIso8601String(),
        ];
    }
}
