<?php

namespace App\Events;

trait BroadcastsByConfig
{
    /** Read by Laravel's BroadcastManager: true skips the queue. */
    public function shouldBroadcastNow(): bool
    {
        return (bool) config('collab.broadcast_now', true);
    }

    public function broadcastQueue(): string
    {
        return 'broadcasts';
    }
}
