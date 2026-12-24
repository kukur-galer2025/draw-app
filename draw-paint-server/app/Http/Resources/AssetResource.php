<?php

namespace App\Http\Resources;

use Illuminate\Http\Request;
use Illuminate\Http\Resources\Json\JsonResource;

class AssetResource extends JsonResource
{
    public function toArray(Request $request): array
    {
        return [
            'id' => $this->id,
            'kind' => $this->kind,
            'mime' => $this->mime,
            'size' => (int) $this->size,
            'sha256' => $this->sha256,
            'filename' => $this->filename,
            'meta' => $this->meta,
            'uploaded_by' => $this->uploaded_by,
            'download_url' => url('/api/v1/notebooks/'.$this->notebook_id.'/assets/'.$this->id.'/download'),
            'created_at' => $this->created_at?->toIso8601String(),
        ];
    }
}
