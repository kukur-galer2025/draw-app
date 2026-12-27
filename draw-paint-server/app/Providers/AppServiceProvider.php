<?php

namespace App\Providers;

use App\Models\User;
use Illuminate\Auth\Notifications\ResetPassword;
use Illuminate\Cache\RateLimiting\Limit;
use Illuminate\Database\Eloquent\Model;
use Illuminate\Http\Request;
use Illuminate\Notifications\Messages\MailMessage;
use Illuminate\Support\Facades\RateLimiter;
use Illuminate\Support\ServiceProvider;

class AppServiceProvider extends ServiceProvider
{
    public function register(): void
    {
        //
    }

    public function boot(): void
    {
        // Catch N+1 queries and silently dropped attributes while developing.
        Model::preventLazyLoading(! $this->app->isProduction());
        Model::preventSilentlyDiscardingAttributes(! $this->app->isProduction());

        $key = fn (Request $r) => $r->user()?->id ?: $r->ip();

        RateLimiter::for('api', fn (Request $r) => Limit::perMinute(300)->by($key($r)));
        // Strokes are batched by the app, but fast writers still send a lot.
        RateLimiter::for('ops', fn (Request $r) => Limit::perMinute(1200)->by('ops:'.$key($r)));
        RateLimiter::for('uploads', fn (Request $r) => Limit::perMinute(240)->by('up:'.$key($r)));
        RateLimiter::for('auth', fn (Request $r) => [
            Limit::perMinute(10)->by('auth:'.$r->ip().'|'.strtolower((string) $r->input('email'))),
            Limit::perMinute(30)->by('auth-ip:'.$r->ip()),
        ]);
        // Guessing the current password from a stolen session must be slow.
        RateLimiter::for('password', fn (Request $r) => Limit::perMinute(6)->by('pw:'.$key($r)));
        RateLimiter::for('ai', fn (Request $r) => Limit::perMinute(6)->by('ai:'.$key($r)));
        // One story is a page, its pictures, and a voice that the browser fetches in many small parts.
        RateLimiter::for('stories', fn (Request $r) => Limit::perMinute(300)->by('story:'.$r->ip()));
        RateLimiter::for('invite-preview', fn (Request $r) => Limit::perMinute(30)->by('inv:'.$r->ip()));

        ResetPassword::toMailUsing(fn (User $user, string $token) => (new MailMessage)
            ->subject('Atur ulang kata sandi Prima-Notes')
            ->action('Buat kata sandi baru', config('collab.public_url').'/reset-password/'.$token.'?email='.urlencode($user->email))
            ->view(['mail.reset-password', 'mail.reset-password-text'], [
                'name' => $user->name,
                'minutes' => config('auth.passwords.'.config('auth.defaults.passwords').'.expire'),
            ]));
    }
}
