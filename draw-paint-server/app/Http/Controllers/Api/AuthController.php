<?php

namespace App\Http\Controllers\Api;

use App\Collab\GoogleAccount;
use App\Collab\Purger;
use App\Collab\Realtime;
use App\Http\Controllers\Controller;
use App\Http\Resources\UserResource;
use App\Models\Conversion;
use App\Models\PaperTemplate;
use App\Models\Story;
use App\Models\User;
use Illuminate\Auth\Events\PasswordReset;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\Hash;
use Illuminate\Support\Facades\Password;
use Illuminate\Support\Facades\Storage;
use Illuminate\Support\Str;
use Illuminate\Validation\Rules\Password as PasswordRule;
use Illuminate\Validation\ValidationException;

class AuthController extends Controller
{
    /** Validation messages people see as they are, in the app and on the web. */
    private const MESSAGES = [
        'name.required' => 'Nama belum diisi.',
        'name.max' => 'Nama paling panjang 80 huruf.',
        'email.required' => 'Email belum diisi.',
        'email.email' => 'Alamat emailnya belum benar.',
        'email.unique' => 'Email ini sudah punya akun. Masuk saja, atau pakai email lain.',
        'password.required' => 'Kata sandi belum diisi.',
        'password.min' => 'Kata sandi minimal 8 karakter.',
        'password.current_password' => 'Kata sandinya belum cocok.',
    ];

    public function register(Request $request): JsonResponse
    {
        $data = $request->validate([
            'name' => ['required', 'string', 'max:80'],
            'email' => ['required', 'string', 'email', 'max:190', 'unique:users,email'],
            'password' => ['required', 'string', PasswordRule::min(8)],
            'device_name' => ['required', 'string', 'max:100'],
        ], self::MESSAGES);

        $user = User::create([
            'name' => $data['name'],
            'email' => Str::lower($data['email']),
            'password' => $data['password'],
        ]);

        return $this->tokenResponse($user, $data['device_name'], 201);
    }

    public function login(Request $request): JsonResponse
    {
        $data = $request->validate([
            'email' => ['required', 'string', 'email'],
            'password' => ['required', 'string'],
            'device_name' => ['required', 'string', 'max:100'],
        ], self::MESSAGES);

        $user = User::where('email', Str::lower($data['email']))->first();
        if (! $user || ! Hash::check($data['password'], $user->password)) {
            throw ValidationException::withMessages(['email' => ['Email atau kata sandinya salah.']]);
        }

        return $this->tokenResponse($user, $data['device_name']);
    }

    /**
     * Sign in with a Google ID token, from Credential Manager in the app or the Google button on the web.
     *
     * Nobody checked the address of an account made with a password, so somebody else may have claimed it first. Google only
     * opens such an account together with its password. After a reset by e-mail the address is proven and no password is needed.
     */
    public function google(Request $request): JsonResponse
    {
        $data = $request->validate([
            'id_token' => ['required', 'string', 'max:4096'],
            'password' => ['sometimes', 'nullable', 'string'],
            'device_name' => ['required', 'string', 'max:100'],
        ]);
        $google = GoogleAccount::fromToken($data['id_token']);

        $user = User::where('google_id', $google->id)->first();
        if (! $user && $user = User::where('email', $google->email)->first()) {
            if ($user->google_id) {
                throw ValidationException::withMessages(['id_token' => ['Email ini sudah terhubung ke akun Google lain. Masuk dengan kata sandi.']]);
            }
            if (! $user->email_verified_at) {
                if (blank($data['password'] ?? null)) {
                    return response()->json([
                        'message' => 'Email ini sudah punya akun. Masukkan kata sandinya sekali untuk menghubungkannya dengan Google.',
                        'code' => 'password_needed',
                        'email' => $google->email,
                    ], 409);
                }
                if (! Hash::check($data['password'], $user->password)) {
                    throw ValidationException::withMessages(['password' => [self::MESSAGES['password.current_password']]]);
                }
            }
        }

        $user ??= new User(['name' => $google->name, 'email' => $google->email]);
        $user->forceFill([
            'google_id' => $google->id,
            'avatar_url' => $user->avatar_url ?? $google->picture,
            'email_verified_at' => $user->email_verified_at ?? now(),
        ])->save();

        return $this->tokenResponse($user, $data['device_name']);
    }

    public function me(Request $request): UserResource
    {
        return new UserResource($request->user());
    }

    public function updateMe(Request $request): UserResource
    {
        $data = $request->validate([
            'name' => ['sometimes', 'string', 'max:80'],
            'color' => ['sometimes', 'nullable', 'regex:/^#[0-9A-Fa-f]{6}$/'],
            'open_tabs' => ['sometimes', 'array', 'max:8'],
            'open_tabs.*' => ['string', 'max:64', 'distinct'],
            'open_tabs_updated_at' => ['required_with:open_tabs', 'integer', 'min:0'],
        ]);
        $user = $request->user();
        $user->fill(array_intersect_key($data, array_flip(['name', 'color'])));
        // Open tabs: an older change from another device is ignored.
        if (array_key_exists('open_tabs', $data) && $data['open_tabs_updated_at'] >= (int) $user->open_tabs_updated_at) {
            $user->forceFill(['open_tabs' => array_values($data['open_tabs']), 'open_tabs_updated_at' => $data['open_tabs_updated_at']]);
        }
        $user->save();

        return new UserResource($user);
    }

    public function changePassword(Request $request): JsonResponse
    {
        $data = $request->validate([
            'current_password' => ['required', 'string', 'current_password:sanctum'],
            'password' => ['required', 'string', PasswordRule::min(8), 'different:current_password'],
            'logout_others' => ['sometimes', 'boolean'],
        ], [
            'current_password.current_password' => 'Kata sandi sekarang salah.',
            'password.min' => 'Kata sandi baru minimal 8 karakter.',
            'password.different' => 'Kata sandi baru harus berbeda dari yang sekarang.',
        ]);
        $user = $request->user();
        $user->forceFill(['password' => $data['password']])->save();
        if ($data['logout_others'] ?? true) {
            $user->tokens()->whereKeyNot($user->currentAccessToken()->getKey())->delete();
        }

        return response()->json(['message' => 'Kata sandi diganti.']);
    }

    public function logout(Request $request): JsonResponse
    {
        $request->user()->currentAccessToken()->delete();

        return response()->json(['message' => 'Keluar.']);
    }

    public function sessions(Request $request): JsonResponse
    {
        $current = $request->user()->currentAccessToken()->getKey();

        return response()->json(['data' => $request->user()->tokens()->latest('last_used_at')->get()->map(fn ($t) => [
            'id' => $t->id,
            'device_name' => $t->name,
            'current' => $t->id === $current,
            'last_used_at' => $t->last_used_at?->toIso8601String(),
            'created_at' => $t->created_at?->toIso8601String(),
        ])]);
    }

    public function revokeSession(Request $request, int $tokenId): JsonResponse
    {
        $deleted = $request->user()->tokens()->whereKey($tokenId)->delete();
        abort_if($deleted === 0, 404);

        return response()->json(['message' => 'Sesi dihapus.']);
    }

    /** Deletes the account, every notebook it owns and its memberships. Confirmed with the password, or with Google again. */
    public function destroy(Request $request): JsonResponse
    {
        $user = $request->user();
        if ($request->filled('id_token')) {
            $request->validate(['id_token' => ['string', 'max:4096']]);
            if (! $user->google_id || GoogleAccount::fromToken($request->string('id_token'))->id !== $user->google_id) {
                throw ValidationException::withMessages(['id_token' => ['Itu bukan akun Google yang dipakai untuk akun ini.']]);
            }
        } else {
            $request->validate(['password' => ['required', 'string', 'current_password:sanctum']], self::MESSAGES);
        }

        foreach ($user->ownedNotebooks()->withTrashed()->get() as $notebook) {
            Realtime::members($notebook, 'notebook.deleted', ['notebook_id' => $notebook->id], $user->id);
            app(Purger::class)->purge($notebook);
        }
        Storage::disk(config('collab.assets.disk'))->deleteDirectory(PaperTemplate::folderFor($user));
        Conversion::where('user_id', $user->id)->get()->each->delete();
        Story::where('user_id', $user->id)->get()->each->delete();
        $user->tokens()->delete();
        $user->delete();

        return response()->json(['message' => 'Akun dihapus.']);
    }

    public function forgotPassword(Request $request): JsonResponse
    {
        $request->validate(['email' => ['required', 'email']], self::MESSAGES);
        // Same answer, equally fast, whether or not the address exists: the mail goes out after the response.
        $email = Str::lower($request->string('email'));
        defer(fn () => Password::sendResetLink(['email' => $email]));

        return response()->json(['message' => 'Kalau email terdaftar, tautan reset sudah dikirim.']);
    }

    public function resetPassword(Request $request): JsonResponse
    {
        $data = $request->validate([
            'token' => ['required', 'string'],
            'email' => ['required', 'email'],
            'password' => ['required', 'string', PasswordRule::min(8)],
        ], self::MESSAGES);

        $status = Password::reset(
            ['email' => Str::lower($data['email']), 'token' => $data['token'], 'password' => $data['password']],
            function (User $user, string $password) {
                $user->forceFill([
                    'password' => $password,
                    'remember_token' => Str::random(60),
                    'email_verified_at' => $user->email_verified_at ?? now(),
                ])->save();
                $user->tokens()->delete();
                event(new PasswordReset($user));
            },
        );

        if ($status !== Password::PASSWORD_RESET) {
            throw ValidationException::withMessages(['email' => ['Link ini sudah tidak berlaku, atau emailnya keliru. Minta link baru, lalu coba lagi.']]);
        }

        return response()->json(['message' => 'Kata sandi diganti. Silakan masuk lagi.']);
    }

    private function tokenResponse(User $user, string $device, int $status = 200): JsonResponse
    {
        $token = $user->createToken($device);

        return response()->json([
            'token' => $token->plainTextToken,
            'token_type' => 'Bearer',
            'user' => (new UserResource($user))->toArray(request()->setUserResolver(fn () => $user)),
        ], $status);
    }
}
