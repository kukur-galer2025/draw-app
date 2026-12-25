<?php

namespace App\Collab;

use Illuminate\Support\Facades\Storage;

/**
 * The Android app offered on /unduh. deploy/cloudpanel/pasang.sh puts two files in storage/app/release:
 * the APK and release.json (version, size, notes). A release that is missing or incomplete is not offered.
 */
class AppRelease
{
    public const APK = 'draw-paint.apk';

    public const INFO = 'release.json';

    /**
     * @return array{version_code: int, version_name: string, size: int, notes: list<string>}|null
     */
    public static function current(): ?array
    {
        $disk = Storage::disk('release');
        $info = $disk->exists(self::INFO) ? json_decode((string) $disk->get(self::INFO), true) : null;
        if (! is_array($info) || ! is_int($info['version_code'] ?? null) || ! is_string($info['version_name'] ?? null)
            || ! $disk->exists(self::APK) || $disk->size(self::APK) !== ($info['size'] ?? null)) {
            return null;
        }

        return [
            'version_code' => $info['version_code'],
            'version_name' => $info['version_name'],
            'size' => $info['size'],
            'notes' => array_values(array_filter((array) ($info['notes'] ?? []), 'is_string')),
        ];
    }

    public static function path(): string
    {
        return Storage::disk('release')->path(self::APK);
    }
}
