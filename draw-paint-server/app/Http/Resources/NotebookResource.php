<?php

namespace App\Http\Resources;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class NotebookResource extends JsonResource
{
    public function toArray(Request $request): array
    {
        $role = $this->resource->roleOf($request->user());

        return [
            'id' => $this->id,
            'title' => $this->title,
            'paper' => $this->paper,
            'settings' => $this->settings,
            'client_ref' => $this->client_ref,
            'owner' => new UserResource($this->whenLoaded('owner')),
            'role' => $role?->value,
            'shelf' => $this->resource->shelfOf($request->user()),
            'tapes_updated_at' => $this->resource->tapesUpdatedAtOf($request->user()),
            'study_version' => $this->resource->studyVersionOf($request->user()),
            'head_seq' => (int) $this->head_seq,
            'version' => (int) $this->version,
            'members_count' => $this->whenCounted('members'),
            'pages_count' => $this->whenCounted('pages'),
            // Picture of the first page, only in the list.
            'cover' => $this->when(array_key_exists('first_preview', $this->resource->getAttributes()), fn () => json_decode((string) $this->first_preview, true)),
            'created_at' => $this->created_at?->toIso8601String(),
            'updated_at' => $this->updated_at?->toIso8601String(),
            'deleted_at' => $this->when($this->deleted_at !== null, fn () => $this->deleted_at->toIso8601String()),
        ];
    }
}
