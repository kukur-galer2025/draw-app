<?php

namespace App\Events;

use Illuminate\Broadcasting\InteractsWithSockets;
use Illuminate\Broadcasting\PresenceChannel;
use Illuminate\Contracts\Broadcasting\ShouldBroadcast;
use Illuminate\Contracts\Broadcasting\ShouldRescue;
use Illuminate\Foundation\Events\Dispatchable;

/**
 * New ops were appended to a notebook. Small batches carry the ops; big
 * ones only carry the seq range and clients fetch them over HTTP.
 */
class OpsAppended implements ShouldBroadcast, ShouldRescue
{
    use BroadcastsByConfig, Dispatchable, InteractsWithSockets;

    /** @param array<int, array>|null $ops */
    public function __construct(
        public string $notebookId,
        public int $fromSeq,
        public int $toSeq,
        public ?int $userId,
        public ?array $ops,
    ) {}

    public function broadcastOn(): array
    {
        return [new PresenceChannel('notebook.'.$this->notebookId)];
    }

    public function broadcastAs(): string
    {
        return 'ops.appended';
    }

    public function broadcastWith(): array
    {
        return [
            'notebook_id' => $this->notebookId,
            'from_seq' => $this->fromSeq,
            'to_seq' => $this->toSeq,
            'user_id' => $this->userId,
            'ops' => $this->ops,
            'inline' => $this->ops !== null,
        ];
    }
}
