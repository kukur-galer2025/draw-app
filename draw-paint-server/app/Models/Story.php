<?php

namespace App\Models;

use Illuminate\Contracts\Filesystem\Filesystem;
use Illuminate\Database\Eloquent\Builder;
use Illuminate\Database\Eloquent\Concerns\HasUlids;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;
use Illuminate\Support\Facades\Storage;

/**
 * Handwritten pages that write themselves again in a browser, with the voice of the writer. Files:
 *   cerita            JSON: when each stroke was written and along which path
 *   {n}-awal          WebP: page n before the strokes
 *   {n}-akhir         WebP: page n with all strokes; the player uncovers it along the path of the pen
 *   suara             MP4 audio, only when there is a voice
 */
class Story extends Model
{
    use HasUlids;

    /** Pieces are appended to real files on this machine, so this never goes to a cloud disk. */
    public const DISK = 'local';

    public const FILE = 'cerita|suara|[0-9]{1,2}-(?:awal|akhir)';

    protected $guarded = ['id'];

    protected $hidden = ['token', 'token_hash'];

    protected static function booted(): void
    {
        static::deleted(fn (self $s) => self::disk()->deleteDirectory($s->folder()));
    }

    protected function casts(): array
    {
        return [
            'token' => 'encrypted',
            'files' => 'array',
            'pages' => 'integer',
            'length_ms' => 'integer',
            'voice' => 'boolean',
            'published_at' => 'datetime',
            'expires_at' => 'datetime',
        ];
    }

    public function user(): BelongsTo
    {
        return $this->belongsTo(User::class);
    }

    /** @param  Builder<self>  $query */
    public function scopeOpen(Builder $query): void
    {
        $query->whereNotNull('published_at')->where('expires_at', '>', now());
    }

    public static function findOpen(string $token): ?self
    {
        return static::query()->open()->where('token_hash', hash('sha256', $token))->first();
    }

    public static function disk(): Filesystem
    {
        return Storage::disk(self::DISK);
    }

    public function folder(): string
    {
        return 'stories/'.$this->getKey();
    }

    public function filePath(string $name): string
    {
        return $this->folder().'/'.$name;
    }

    public function received(string $name): int
    {
        return self::disk()->exists($this->filePath($name)) ? self::disk()->size($this->filePath($name)) : 0;
    }

    public function url(): string
    {
        return config('collab.public_url').'/c/'.$this->token;
    }

    /** @return list<string> */
    public static function fileNames(int $pages, bool $voice): array
    {
        $names = ['cerita'];
        for ($i = 0; $i < $pages; $i++) {
            array_push($names, "{$i}-awal", "{$i}-akhir");
        }

        return $voice ? [...$names, 'suara'] : $names;
    }

    public static function mime(string $name): string
    {
        return match (true) {
            $name === 'cerita' => 'application/json',
            $name === 'suara' => 'audio/mp4',
            default => 'image/webp',
        };
    }
}
