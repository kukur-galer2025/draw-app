<?php

namespace App\Collab;

use App\Events\NotebookChanged;
use App\Events\UserNotified;
use App\Models\Notebook;
use App\Models\User;

/**
 * Small helpers so controllers stay readable. Every event from a request is
 * sent "toOthers": the device that made the change already has it.
 */
class Realtime
{
    public static function notebook(Notebook $notebook, string $kind, array $data = [], ?User $by = null): void
    {
        broadcast(new NotebookChanged($notebook->getKey(), $kind, $data, $by?->getKey()))->toOthers();
    }

    public static function user(int $userId, string $kind, array $data = []): void
    {
        broadcast(new UserNotified($userId, $kind, $data))->toOthers();
    }

    /** Notify every member's personal channel (e.g. notebook deleted). */
    public static function members(Notebook $notebook, string $kind, array $data = [], ?int $except = null): void
    {
        $notebook->members()->pluck('user_id')
            ->reject(fn ($id) => $id === $except)
            ->each(fn ($id) => self::user((int) $id, $kind, $data));
    }
}
