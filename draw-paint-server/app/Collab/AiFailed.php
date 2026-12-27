<?php

namespace App\Collab;

/** The AI service gave no usable answer. The message is shown to the user. */
class AiFailed extends \RuntimeException
{
    /** @param  string  $reason  busy, quota, blocked, incomplete or off */
    public function __construct(public readonly string $reason, string $message, public readonly int $status)
    {
        parent::__construct($message);
    }
}
