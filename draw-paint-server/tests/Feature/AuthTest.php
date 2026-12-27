<?php

namespace Tests\Feature;

use App\Enums\Role;
use App\Models\User;
use Illuminate\Auth\Notifications\ResetPassword;
use Illuminate\Support\Facades\Http;
use Illuminate\Support\Facades\Notification;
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

    public function test_google_login_creates_then_reuses_account(): void
    {
        config(['collab.google.client_ids' => ['app-client.apps.googleusercontent.com']]);
        Http::fake(['oauth2.googleapis.com/*' => Http::response([
            'aud' => 'app-client.apps.googleusercontent.com', 'iss' => 'https://accounts.google.com',
            'sub' => 'g-123', 'email' => 'Siswa@Gmail.com', 'email_verified' => 'true', 'name' => 'Siswa',
            'exp' => (string) (time() + 3600), 'picture' => 'https://example.com/a.png',
        ])]);

        $first = $this->postJson('/api/v1/auth/google', ['id_token' => 'tok', 'device_name' => 'HP'])->assertOk();
        $second = $this->postJson('/api/v1/auth/google', ['id_token' => 'tok', 'device_name' => 'Tablet'])->assertOk();
        $this->assertSame($first->json('user.id'), $second->json('user.id'));
        $this->assertSame(1, User::where('email', 'siswa@gmail.com')->count());
    }

    public function test_google_login_rejects_wrong_audience_and_when_disabled(): void
    {
        $this->postJson('/api/v1/auth/google', ['id_token' => 'tok', 'device_name' => 'HP'])->assertStatus(503);

        config(['collab.google.client_ids' => ['app-client']]);
        Http::fake(['oauth2.googleapis.com/*' => Http::response([
            'aud' => 'aplikasi-lain', 'iss' => 'accounts.google.com', 'sub' => 'g-1', 'email' => 'x@gmail.com',
            'email_verified' => true, 'exp' => time() + 3600,
        ])]);
        $this->postJson('/api/v1/auth/google', ['id_token' => 'tok', 'device_name' => 'HP'])
            ->assertUnprocessable()->assertJsonValidationErrors('id_token');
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
