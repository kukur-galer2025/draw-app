<?php

namespace App\Enums;

enum Role: string
{
    case Owner = 'owner';
    case Editor = 'editor';
    case Viewer = 'viewer';

    public function rank(): int
    {
        return match ($this) {
            self::Owner => 3,
            self::Editor => 2,
            self::Viewer => 1,
        };
    }

    public function canEdit(): bool
    {
        return $this->rank() >= self::Editor->rank();
    }

    public function atLeast(Role $other): bool
    {
        return $this->rank() >= $other->rank();
    }

    /** Roles that can be given through invites or role changes. */
    public static function assignable(): array
    {
        return [self::Editor->value, self::Viewer->value];
    }
}
