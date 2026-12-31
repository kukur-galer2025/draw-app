<?php

namespace App\Events;

use Illuminate\Broadcasting\InteractsWithSockets;
use Illuminate\Broadcasting\PresenceChannel;
use Illuminate\Contracts\Broadcasting\ShouldBroadcast;
use Illuminate\Contracts\Broadcasting\ShouldRescue;
use Illuminate\Foundation\Events\Dispatchable;

/**
 * Anything except ops: metadata, pages, members, assets, recordings,
 * snapshots. `kind` tells the client what to refresh.
 */
class NotebookChanged implements ShouldBroadcast, ShouldRescue
{
    use BroadcastsByConfig, Dispatchable, InteractsWithSockets;

    public function __construct(
        public string $notebookId,
        public string $kind,
        public array $data = [],
        public ?int $userId = null,
    ) {}

    public function broadcastOn(): array
    {
        return [new PresenceChannel('notebook.'.$this->notebookId)];
    }

    public function broadcastAs(): string
    {
        return 'notebook.changed';
    }

    public function broadcastWith(): array
    {
        return [
            'notebook_id' => $this->notebookId,
            'kind' => $this->kind,
            'user_id' => $this->userId,
            'data' => $this->data,
        ];
    }
}
