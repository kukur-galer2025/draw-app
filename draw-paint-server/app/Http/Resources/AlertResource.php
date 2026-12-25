<?php

namespace App\Http\Resources;

use App\Models\Alert;
use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;
use Illuminate\Support\Str;

/** @mixin Alert */
class AlertResource extends JsonResource
{
    /**
     * @return array<string, mixed>
     */
    public function toArray(Request $request): array
    {
        $c = $this->comment;

        return [
            'id' => $this->id,
            'kind' => $this->kind,
            'read' => $this->read_at !== null,
            'created_at' => $this->created_at?->toIso8601String(),
            'notebook' => ['id' => $this->notebook_id, 'title' => $this->notebook->title],
            'page_id' => $c->page_id,
            'comment_id' => $c->id,
            'thread_id' => $c->parent_id ?? $c->id,
            'body' => Str::limit($c->body, 280),
            'user' => $c->user ? ['id' => $c->user->id, 'name' => $c->user->name, 'color' => $c->user->displayColor()] : null,
        ];
    }
}
