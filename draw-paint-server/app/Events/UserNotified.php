<?php

namespace App\Events;

use Illuminate\Broadcasting\InteractsWithSockets;
use Illuminate\Broadcasting\PrivateChannel;
use Illuminate\Contracts\Broadcasting\ShouldBroadcast;
use Illuminate\Contracts\Broadcasting\ShouldRescue;
use Illuminate\Foundation\Events\Dispatchable;

/** Per-user feed: added to / removed from a notebook, notebook deleted... */
class UserNotified implements ShouldBroadcast, ShouldRescue
{
    use BroadcastsByConfig, Dispatchable, InteractsWithSockets;

    public function __construct(
        public int $userId,
        public string $kind,
        public array $data = [],
    ) {}

    public function broadcastOn(): array
    {
        return [new PrivateChannel('App.Models.User.'.$this->userId)];
    }

    public function broadcastAs(): string
    {
        return 'user.notified';
    }

    public function broadcastWith(): array
    {
        return ['kind' => $this->kind, 'data' => $this->data];
    }
}
