<?php

namespace App\Collab;

use App\Models\Asset;
use App\Models\Notebook;
use App\Models\User;
use Illuminate\Database\UniqueConstraintViolationException;
use Illuminate\Support\Facades\Storage;
use Illuminate\Validation\ValidationException;

/** Content-addressed asset storage: identical bytes in a notebook are stored once. */
class AssetStore
{
    /** MIME types as detected from file contents, per asset kind. */
    public const DETECTED = [
        'image' => ['image/png', 'image/jpeg', 'image/webp', 'image/gif'],
        'thumbnail' => ['image/png', 'image/jpeg', 'image/webp'],
        'audio' => ['audio/aac', 'audio/x-hx-aac-adts', 'audio/aacp', 'audio/mp4', 'audio/x-m4a', 'audio/m4a', 'video/mp4', 'audio/mpeg', 'audio/ogg', 'video/ogg', 'audio/webm', 'video/webm', 'audio/wav', 'audio/x-wav', 'audio/vnd.wave', 'application/octet-stream'],
        'snapshot' => ['image/png', 'image/webp', 'application/zip', 'application/octet-stream'],
        'font' => ['font/ttf', 'font/otf', 'font/sfnt', 'application/font-sfnt', 'application/x-font-ttf', 'application/x-font-otf', 'application/vnd.ms-opentype', 'application/octet-stream'],
    ];

    public static function kinds(): array
    {
        return array_keys(self::DETECTED);
    }

    public function checkType(string $kind, string $detected, string $field = 'file'): void
    {
        if (! in_array($detected, self::DETECTED[$kind] ?? [], true)) {
            throw ValidationException::withMessages([$field => ["Tipe file {$detected} tidak cocok untuk jenis {$kind}."]]);
        }
    }

    /** MIME type sniffed from the bytes, never from the file name or the client. */
    public function sniff(string $path): string
    {
        return (string) (new \finfo(FILEINFO_MIME_TYPE))->file($path);
    }

    public function find(Notebook $notebook, string $sha256): ?Asset
    {
        return Asset::where('notebook_id', $notebook->getKey())->where('sha256', $sha256)->first();
    }

    /**
     * @param  resource|string  $contents  stream or local file path
     */
    public function store(Notebook $notebook, User $user, string $kind, string $mime, string $sha256, int $size, $contents, ?string $filename, ?array $meta): array
    {
        if ($existing = $this->find($notebook, $sha256)) {
            // Counts as new again for the daily cleanup of unused files.
            $existing->touch();

            return [$existing, false];
        }

        $disk = config('collab.assets.disk');
        $path = Asset::pathFor($notebook->getKey(), $sha256);
        $stream = is_string($contents) ? fopen($contents, 'rb') : $contents;
        Storage::disk($disk)->writeStream($path, $stream);
        if (is_resource($stream)) {
            fclose($stream);
        }

        try {
            $asset = Asset::create([
                'notebook_id' => $notebook->getKey(),
                'uploaded_by' => $user->getKey(),
                'kind' => $kind,
                'mime' => $mime,
                'size' => $size,
                'sha256' => $sha256,
                'disk' => $disk,
                'path' => $path,
                'filename' => $filename ? mb_substr($filename, 0, 200) : null,
                'meta' => $meta,
            ]);
        } catch (UniqueConstraintViolationException) {
            // Same file uploaded twice at the same moment: keep the first.
            return [$this->find($notebook, $sha256), false];
        }

        return [$asset, true];
    }
}
