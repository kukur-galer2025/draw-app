<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Models\User;
use Illuminate\Auth\Notifications\ResetPassword;
use Illuminate\Http\Client\Factory;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\Notification;
use Illuminate\Support\Facades\Password;
use Illuminate\Testing\TestResponse;
use Tests\TestCase;

class AuthTest extends TestCase
{
    public function test_register_returns_token_and_profile(): void
    {
        $res = $this->postJson('/api/v1/auth/register', [
            'name' => 'Prima', 'email' => 'Prima@Example.com', 'password' => 'rahasia123', 'device_name' => 'POCO Pad M1',
        ])->assertCreated()->assertJsonStructure(['token', 'token_type', 'user' => ['id', 'name', 'email', 'color']]);

        $this->assertSame('prima@example.com', $res->json('user.email'));
        $this->getJson('/api/v1/me', ['Authorization' => 'Bearer '.$res->json('token')])
            ->assertOk()->assertJsonPath('data.email', 'prima@example.com');
    }

    public function test_register_validates_input_and_unique_email(): void
    {
        $this->user(['email' => 'ada@example.com']);
        $this->postJson('/api/v1/auth/register', ['name' => '', 'email' => 'ada@example.com', 'password' => '123', 'device_name' => 'x'])
            ->assertUnprocessable()->assertJsonValidationErrors([
                'name' => 'Nama belum diisi.', 'email' => 'Email ini sudah punya akun.', 'password' => 'Kata sandi minimal 8 karakter.',
            ]);
    }

    public function test_login_with_correct_and_wrong_password(): void
    {
        $this->user(['email' => 'a@example.com', 'password' => 'benar1234']);
        $this->postJson('/api/v1/auth/login', ['email' => 'A@example.com', 'password' => 'benar1234', 'device_name' => 'HP'])
            ->assertOk()->assertJsonStructure(['token']);
        $this->postJson('/api/v1/auth/login', ['email' => 'a@example.com', 'password' => 'salah', 'device_name' => 'HP'])
            ->assertUnprocessable()->assertJsonValidationErrors('email');
    }

    public function test_login_is_rate_limited(): void
    {
        $this->user(['email' => 'a@example.com']);
        for ($i = 0; $i < 10; $i++) {
            $this->postJson('/api/v1/auth/login', ['email' => 'a@example.com', 'password' => 'x', 'device_name' => 'HP'])->assertUnprocessable();
        }
        $this->postJson('/api/v1/auth/login', ['email' => 'a@example.com', 'password' => 'x', 'device_name' => 'HP'])->assertStatus(429);
    }

    public function test_api_requires_token(): void
    {
        $this->getJson('/api/v1/me')->assertUnauthorized();
        $this->getJson('/api/v1/notebooks')->assertUnauthorized();
    }

    public function test_logout_revokes_only_current_token(): void
    {
        $user = $this->user(['password' => 'benar1234']);
        $a = $this->postJson('/api/v1/auth/login', ['email' => $user->email, 'password' => 'benar1234', 'device_name' => 'Tablet'])->json('token');
        $b = $this->postJson('/api/v1/auth/login', ['email' => $user->email, 'password' => 'benar1234', 'device_name' => 'HP'])->json('token');

        $this->postJson('/api/v1/auth/logout', [], ['Authorization' => "Bearer $a"])->assertOk();
        $this->app['auth']->forgetGuards();
        $this->getJson('/api/v1/me', ['Authorization' => "Bearer $a"])->assertUnauthorized();
        $this->app['auth']->forgetGuards();
        $this->getJson('/api/v1/me', ['Authorization' => "Bearer $b"])->assertOk();
    }

    public function test_sessions_list_and_revoke(): void
    {
        $user = $this->user(['password' => 'benar1234']);
        $a = $this->postJson('/api/v1/auth/login', ['email' => $user->email, 'password' => 'benar1234', 'device_name' => 'Tablet'])->json('token');
        $this->postJson('/api/v1/auth/login', ['email' => $user->email, 'password' => 'benar1234', 'device_name' => 'HP'])->json('token');

        $list = $this->getJson('/api/v1/me/sessions', ['Authorization' => "Bearer $a"])->assertOk()->json('data');
        $this->assertCount(2, $list);
        $other = collect($list)->firstWhere('current', false);
        $this->assertSame('HP', $other['device_name']);

        $this->deleteJson('/api/v1/me/sessions/'.$other['id'], [], ['Authorization' => "Bearer $a"])->assertOk();
        $this->assertSame(1, $user->tokens()->count());
        $this->deleteJson('/api/v1/me/sessions/999999', [], ['Authorization' => "Bearer $a"])->assertNotFound();
    }

    public function test_update_profile_and_color(): void
    {
        $user = $this->user();
        $this->as($user)->patchJson('/api/v1/me', ['name' => 'Baru', 'color' => '#123ABC'])
            ->assertOk()->assertJsonPath('data.name', 'Baru')->assertJsonPath('data.color', '#123ABC');
        $this->patchJson('/api/v1/me', ['color' => 'merah'])->assertUnprocessable();
    }

    public function test_open_tabs_sync_between_devices_and_newest_wins(): void
    {
        $user = $this->user();
        $this->as($user)->getJson('/api/v1/me')->assertJsonPath('data.open_tabs', [])->assertJsonPath('data.open_tabs_updated_at', 0);

        $this->patchJson('/api/v1/me', ['open_tabs' => ['a', 'b'], 'open_tabs_updated_at' => 2000])
            ->assertOk()->assertJsonPath('data.open_tabs', ['a', 'b']);
        // Older change from another device: ignored, the name still changes.
        $this->patchJson('/api/v1/me', ['name' => 'Rina', 'open_tabs' => ['c'], 'open_tabs_updated_at' => 1000])
            ->assertOk()->assertJsonPath('data.open_tabs', ['a', 'b'])->assertJsonPath('data.name', 'Rina')
            ->assertJsonPath('data.open_tabs_updated_at', 2000);

        $this->patchJson('/api/v1/me', ['open_tabs' => array_map(fn ($i) => "nb$i", range(1, 9)), 'open_tabs_updated_at' => 3000])
            ->assertUnprocessable()->assertJsonValidationErrors('open_tabs');
        $this->patchJson('/api/v1/me', ['open_tabs' => ['a']])->assertUnprocessable()->assertJsonValidationErrors('open_tabs_updated_at');

        // Other people never see someone's tabs.
        $friend = $this->user();
        $nb = $this->notebookOf($user);
        $this->share($nb, $friend, Role::Viewer);
        $members = collect($this->as($friend)->getJson("/api/v1/notebooks/{$nb->id}/members")->assertOk()->json('data'));
        $owner = $members->firstWhere('user.id', $user->id);
        $this->assertArrayNotHasKey('open_tabs', $owner['user']);
    }

    public function test_change_password_logs_out_other_devices(): void
    {
        $user = $this->user(['password' => 'lama12345']);
        $a = $this->postJson('/api/v1/auth/login', ['email' => $user->email, 'password' => 'lama12345', 'device_name' => 'Tablet'])->json('token');
        $this->postJson('/api/v1/auth/login', ['email' => $user->email, 'password' => 'lama12345', 'device_name' => 'HP']);

        $this->putJson('/api/v1/me/password', ['current_password' => 'salah', 'password' => 'baru12345'], ['Authorization' => "Bearer $a"])
            ->assertUnprocessable();
        $this->putJson('/api/v1/me/password', ['current_password' => 'lama12345', 'password' => 'baru12345'], ['Authorization' => "Bearer $a"])
            ->assertOk();
        $this->assertSame(1, $user->tokens()->count());
        $this->postJson('/api/v1/auth/login', ['email' => $user->email, 'password' => 'baru12345', 'device_name' => 'HP'])->assertOk();
    }

    public function test_password_reset_flow(): void
    {
        Notification::fake();
        $user = $this->user(['email' => 'lupa@example.com']);

        $this->postJson('/api/v1/auth/forgot-password', ['email' => 'tidakada@example.com'])->assertOk();
        $this->postJson('/api/v1/auth/forgot-password', ['email' => 'lupa@example.com'])->assertOk();

        $token = null;
        Notification::assertSentTo($user, ResetPassword::class, function (ResetPassword $n) use (&$token, $user) {
            $token = $n->token;
            $url = $n->toMail($user)->actionUrl;
            $this->assertStringStartsWith('https://draw.amania.id/reset-password/', $url);
            $html = (string) $n->toMail($user)->render();
            $this->assertStringContainsString('Buat kata sandi baru', $html);
            $this->assertStringContainsString(e($url), $html);

            return true;
        });

        $this->get('/reset-password/'.$token.'?email=lupa@example.com')->assertOk()->assertSee('Atur ulang kata sandi');
        $this->postJson('/api/v1/auth/reset-password', ['token' => 'salah', 'email' => 'lupa@example.com', 'password' => 'baru12345'])
            ->assertUnprocessable();
        $this->postJson('/api/v1/auth/reset-password', ['token' => $token, 'email' => 'lupa@example.com', 'password' => 'baru12345'])
            ->assertOk();
        $this->postJson('/api/v1/auth/login', ['email' => 'lupa@example.com', 'password' => 'baru12345', 'device_name' => 'HP'])->assertOk();
    }

    /** Google answers every token check with these claims. */
    private function googleSays(array $claims = []): void
    {
        config(['collab.google.client_ids' => ['web-client.apps.googleusercontent.com']]);
        Http::swap(new Factory);
        Http::preventStrayRequests();
        Http::fake(['oauth2.googleapis.com/*' => Http::response($claims + [
            'aud' => 'web-client.apps.googleusercontent.com', 'iss' => 'https://accounts.google.com',
            'sub' => 'g-123', 'email' => 'Siswa@Gmail.com', 'email_verified' => 'true', 'name' => 'Siswa',
            'exp' => (string) (time() + 3600), 'picture' => 'https://example.com/a.png',
        ])]);
    }

    private function google(array $extra = []): TestResponse
    {
        return $this->postJson('/api/v1/auth/google', $extra + ['id_token' => 'tok', 'device_name' => 'HP']);
    }

    public function test_google_creates_an_account_without_a_password_and_reuses_it(): void
    {
        $this->googleSays();
        $first = $this->google()->assertOk()
            ->assertJsonPath('user.email', 'siswa@gmail.com')->assertJsonPath('user.name', 'Siswa')
            ->assertJsonPath('user.has_google', true)->assertJsonPath('user.has_password', false);
        // The address may change at Google; the account stays the same.
        $this->googleSays(['email' => 'baru@gmail.com']);
        $this->assertSame($first->json('user.id'), $this->google()->assertOk()->json('user.id'));
        $this->assertSame(1, User::count());

        $this->postJson('/api/v1/auth/login', ['email' => 'siswa@gmail.com', 'password' => 'apa pun 123', 'device_name' => 'HP'])
            ->assertUnprocessable()->assertJsonValidationErrors('email');
    }

    public function test_google_asks_for_the_password_once_before_opening_an_account_nobody_verified(): void
    {
        $user = $this->user(['email' => 'siswa@gmail.com', 'password' => 'benar1234', 'email_verified_at' => null]);
        $this->googleSays();

        $this->google()->assertConflict()->assertJsonPath('code', 'password_needed')->assertJsonPath('email', 'siswa@gmail.com')
            ->assertJsonMissingPath('token');
        $this->google(['password' => 'salah1234'])->assertUnprocessable()->assertJsonValidationErrors('password');
        $this->assertNull($user->refresh()->google_id);

        $this->google(['password' => 'benar1234'])->assertOk()->assertJsonPath('user.id', $user->id)->assertJsonPath('user.has_password', true);
        $this->google()->assertOk()->assertJsonPath('user.id', $user->id);
        $this->postJson('/api/v1/auth/login', ['email' => 'siswa@gmail.com', 'password' => 'benar1234', 'device_name' => 'HP'])->assertOk();
    }

    public function test_somebody_who_claimed_an_address_first_loses_it_after_a_reset_and_google_then_opens_it(): void
    {
        $user = $this->user(['email' => 'siswa@gmail.com', 'password' => 'milik penyerobot', 'email_verified_at' => null]);
        $theirs = $user->createToken('HP penyerobot')->plainTextToken;
        $token = Password::createToken($user);
        $this->postJson('/api/v1/auth/reset-password', ['token' => $token, 'email' => 'siswa@gmail.com', 'password' => 'milik pemilik'])->assertOk();
        $this->withToken($theirs)->getJson('/api/v1/me')->assertUnauthorized();

        $this->googleSays();
        $this->google()->assertOk()->assertJsonPath('user.id', $user->id);
    }

    public function test_an_address_that_belongs_to_another_google_account_stays_closed(): void
    {
        $user = $this->user(['email' => 'siswa@gmail.com', 'google_id' => 'g-lama', 'email_verified_at' => now()]);
        $this->googleSays();
        $this->google()->assertUnprocessable()->assertJsonValidationErrors('id_token');
        $this->assertSame('g-lama', $user->refresh()->google_id);
    }

    public function test_google_tokens_for_others_expired_or_unverified_are_refused(): void
    {
        foreach ([['aud' => 'aplikasi-lain'], ['iss' => 'penipu.example'], ['email_verified' => 'false'], ['exp' => time() - 1], ['sub' => '']] as $claims) {
            $this->googleSays($claims);
            $this->google()->assertUnprocessable()->assertJsonValidationErrors('id_token');
        }
        $this->assertSame(0, User::count());
    }

    public function test_google_that_is_off_or_out_of_reach_says_so(): void
    {
        config(['collab.google.client_ids' => []]);
        $this->google()->assertStatus(503);
        $this->getJson('/api/v1/config')->assertOk()->assertJsonPath('google', null);

        $this->googleSays();
        $this->getJson('/api/v1/config')->assertOk()->assertJsonPath('google.client_id', 'web-client.apps.googleusercontent.com');
        Http::swap(new Factory);
        Http::fake(['oauth2.googleapis.com/*' => Http::failedConnection()]);
        $this->google()->assertStatus(502)->assertJsonPath('message', 'Google sedang tidak bisa dihubungi. Coba lagi sebentar lagi.');
    }

    public function test_an_account_without_a_password_is_deleted_with_google_or_gets_a_password_by_email(): void
    {
        $this->googleSays();
        $user = User::findOrFail($this->google()->json('user.id'));

        $token = Password::createToken($user);
        $this->postJson('/api/v1/auth/reset-password', ['token' => $token, 'email' => $user->email, 'password' => 'baru12345'])->assertOk();
        $this->assertNotNull($user->refresh()->password);
        $user->forceFill(['password' => null])->save();

        $this->as($user)->deleteJson('/api/v1/me', ['password' => ''])->assertUnprocessable()->assertJsonValidationErrors('password');
        $this->googleSays(['sub' => 'g-orang-lain']);
        $this->deleteJson('/api/v1/me', ['id_token' => 'tok'])->assertUnprocessable()->assertJsonValidationErrors('id_token');
        $this->googleSays();
        $this->deleteJson('/api/v1/me', ['id_token' => 'tok'])->assertOk();
        $this->assertModelMissing($user);
    }

    public function test_delete_account_removes_owned_notebooks_and_memberships(): void
    {
        $owner = $this->user(['password' => 'benar1234']);
        $other = $this->user();
        $mine = $this->notebookOf($owner);
        $theirs = $this->notebookOf($other);
        $this->share($theirs, $owner, Role::Editor);

        $this->as($owner)->deleteJson('/api/v1/me', ['password' => 'salah'])->assertUnprocessable();
        $this->deleteJson('/api/v1/me', ['password' => 'benar1234'])->assertOk();

        $this->assertModelMissing($owner);
        $this->assertDatabaseMissing('notebooks', ['id' => $mine->id]);
        $this->assertDatabaseHas('notebooks', ['id' => $theirs->id]);
        $this->assertDatabaseMissing('notebook_members', ['user_id' => $owner->id]);
    }
}
