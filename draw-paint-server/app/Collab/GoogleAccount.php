<?php

namespace App\Collab;

use Illuminate\Http\Client\ConnectionException;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Str;
use Illuminate\Validation\ValidationException;

/** The person behind a Google ID token, after Google confirmed that the token is real and meant for this server. */
final readonly class GoogleAccount
{
    private const ISSUERS = ['accounts.google.com', 'https://accounts.google.com'];

    private function __construct(
        public string $id,
        public string $email,
        public string $name,
        public ?string $picture,
    ) {}

    /** Web client ID that the app and the website ask Google with, or null when sign-in with Google is off. */
    public static function clientId(): ?string
    {
        return array_values(config('collab.google.client_ids'))[0] ?? null;
    }

    public static function fromToken(string $idToken): self
    {
        abort_unless(self::clientId() !== null, 503, 'Masuk dengan Google belum aktif di server ini.');

        try {
            $response = Http::timeout(10)->get('https://oauth2.googleapis.com/tokeninfo', ['id_token' => $idToken]);
        } catch (ConnectionException) {
            abort(502, 'Google sedang tidak bisa dihubungi. Coba lagi sebentar lagi.');
        }
        abort_if($response->serverError() || $response->tooManyRequests(), 502, 'Google sedang tidak bisa dihubungi. Coba lagi sebentar lagi.');

        $claims = (array) $response->json();
        $valid = $response->ok()
            && in_array($claims['aud'] ?? null, config('collab.google.client_ids'), true)
            && in_array($claims['iss'] ?? null, self::ISSUERS, true)
            && in_array($claims['email_verified'] ?? null, [true, 'true'], true)
            && (int) ($claims['exp'] ?? 0) > time()
            && ! empty($claims['sub']) && ! empty($claims['email']);
        if (! $valid) {
            throw ValidationException::withMessages(['id_token' => ['Google tidak mengenali permintaan masuk ini. Coba lagi.']]);
        }

        $email = Str::lower($claims['email']);
        $name = trim((string) ($claims['name'] ?? ''));

        return new self((string) $claims['sub'], $email, Str::limit($name !== '' ? $name : Str::before($email, '@'), 80, ''), $claims['picture'] ?? null);
    }
}
