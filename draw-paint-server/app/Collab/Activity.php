<?php

namespace App\Collab;

use App\Models\Notebook;
use App\Models\NotebookEvent;
use App\Models\User;

class Activity
{
    public static function log(Notebook $notebook, ?User $user, string $action, array $meta = []): void
    {
        NotebookEvent::create([
            'notebook_id' => $notebook->getKey(),
            'user_id' => $user?->getKey(),
            'action' => $action,
            'meta' => $meta ?: null,
        ]);
    }
}
