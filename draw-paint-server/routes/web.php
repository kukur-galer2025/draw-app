<?php

use App\Http\Controllers\DownloadController;
use App\Http\Controllers\StoryPageController;
use App\Models\Invite;
use App\Models\Story;
use Illuminate\Support\Facades\Route;

Route::get('/', fn () => view('home'));

// Privacy policy (Google Play requires a public URL). /privacy is an alias for the Play listing.
Route::get('/privasi', fn () => view('privacy', [
    'contact' => config('collab.privacy_contact'),
    'trashDays' => config('collab.trash_days'),
    'convertHours' => config('collab.convert.keep_hours'),
    'storyDays' => config('collab.stories.max_days'),
]))->name('privacy');
Route::redirect('/privacy', '/privasi', 301);

// Android app download.
Route::get('/unduh', [DownloadController::class, 'page'])->name('download');
Route::get('/unduh/draw-paint.apk', [DownloadController::class, 'apk'])->middleware('throttle:invite-preview')->name('download.apk');

// Notebooks in the browser: reading for every member, writing for owners and editors (iPhone, laptop).
Route::view('/app', 'viewer')->name('viewer');

// Invite landing page: opens the app, or explains how to get it.
Route::get('/i/{token}', function (string $token) {
    $invite = Invite::findByToken($token);
    $invite?->load('notebook.owner');

    return response()->view('invite', [
        'token' => $token,
        'invite' => $invite,
        'problem' => $invite ? $invite->problem() : 'not_found',
        'appUrl' => config('collab.app_scheme').'://invite/'.$token,
        'intentUrl' => 'intent://invite/'.$token.'#Intent;scheme='.config('collab.app_scheme').';package='.config('collab.android_package').';end',
    ], $invite ? 200 : 404);
})->middleware('throttle:invite-preview')->where('token', '[A-Za-z0-9]{16,64}')->name('invite.landing');

// A page that writes itself again, with the voice of its writer. The files have no extension on purpose:
// the web server answers addresses like .webp itself and would never ask this app.
Route::prefix('/c/{token}')->middleware('throttle:stories')->where(['token' => '[A-Za-z0-9]{32}'])->name('story.')->group(function () {
    Route::get('/', [StoryPageController::class, 'show'])->name('show');
    Route::get('/{file}', [StoryPageController::class, 'file'])->where('file', Story::FILE)->name('file');
});

Route::get('/reset-password/{token}', fn (string $token) => view('reset-password', [
    'token' => $token,
    'email' => request('email'),
]))->name('password.reset');
