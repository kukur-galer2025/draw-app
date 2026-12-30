<?php

use App\Http\Controllers\Api\ActivityController;
use App\Http\Controllers\Api\AiController;
use App\Http\Controllers\Api\AlertController;
use App\Http\Controllers\Api\AssetController;
use App\Http\Controllers\Api\AuthController;
use App\Http\Controllers\Api\CommentController;
use App\Http\Controllers\Api\ConversionController;
use App\Http\Controllers\Api\InviteController;
use App\Http\Controllers\Api\MetaController;
use App\Http\Controllers\Api\NotebookController;
use App\Http\Controllers\Api\OpController;
use App\Http\Controllers\Api\PageController;
use App\Http\Controllers\Api\PaperTemplateController;
use App\Http\Controllers\Api\RecordingController;
use App\Http\Controllers\Api\SearchController;
use App\Http\Controllers\Api\SnapshotController;
use App\Http\Controllers\Api\StoryController;
use App\Http\Controllers\Api\StudyController;
use App\Http\Controllers\Api\StudyDaysController;
use App\Http\Controllers\Api\TapeController;
use App\Http\Controllers\Api\UploadController;
use App\Models\Story;
use Illuminate\Support\Facades\Route;

Route::prefix('v1')->name('v1.')->group(function () {
    Route::get('config', [MetaController::class, 'config'])->name('config');
    Route::get('health', [MetaController::class, 'health'])->name('health');

    Route::middleware('throttle:auth')->prefix('auth')->name('auth.')->group(function () {
        Route::post('register', [AuthController::class, 'register'])->name('register');
        Route::post('login', [AuthController::class, 'login'])->name('login');
        Route::post('google', [AuthController::class, 'google'])->name('google');
        Route::post('forgot-password', [AuthController::class, 'forgotPassword'])->name('forgot');
        Route::post('reset-password', [AuthController::class, 'resetPassword'])->name('reset');
    });

    Route::get('invites/{token}', [InviteController::class, 'preview'])
        ->middleware('throttle:invite-preview')->name('invites.preview');

    Route::middleware(['auth:sanctum', 'throttle:api'])->group(function () {
        Route::get('me', [AuthController::class, 'me'])->name('me');
        Route::patch('me', [AuthController::class, 'updateMe'])->name('me.update');
        Route::delete('me', [AuthController::class, 'destroy'])->name('me.destroy');
        Route::put('me/password', [AuthController::class, 'changePassword'])->middleware('throttle:password')->name('me.password');
        Route::get('me/study-days', [StudyDaysController::class, 'show'])->name('me.study-days');
        Route::put('me/study-days', [StudyDaysController::class, 'update'])->name('me.study-days.update');
        Route::post('auth/logout', [AuthController::class, 'logout'])->name('auth.logout');
        Route::get('me/sessions', [AuthController::class, 'sessions'])->name('sessions');
        Route::delete('me/sessions/{tokenId}', [AuthController::class, 'revokeSession'])->whereNumber('tokenId')->name('sessions.revoke');

        Route::get('alerts', [AlertController::class, 'index'])->name('alerts.index');
        Route::post('alerts/read', [AlertController::class, 'read'])->name('alerts.read');

        Route::post('invites/{token}/accept', [InviteController::class, 'accept'])->name('invites.accept');

        Route::get('templates', [PaperTemplateController::class, 'index'])->name('templates.index');
        Route::post('templates', [PaperTemplateController::class, 'store'])->name('templates.store');
        Route::get('templates/{template}/image', [PaperTemplateController::class, 'image'])->name('templates.image');
        Route::delete('templates/{template}', [PaperTemplateController::class, 'destroy'])->name('templates.destroy');

        Route::middleware('throttle:uploads')->prefix('conversions')->name('conversions.')->group(function () {
            Route::post('/', [ConversionController::class, 'store'])->name('store');
            Route::put('{conversion}/content', [ConversionController::class, 'content'])->name('content');
            Route::get('{conversion}', [ConversionController::class, 'show'])->name('show');
            Route::get('{conversion}/pdf', [ConversionController::class, 'pdf'])->name('pdf');
            Route::delete('{conversion}', [ConversionController::class, 'destroy'])->name('destroy');
        });

        Route::middleware('throttle:uploads')->prefix('stories')->name('stories.')->group(function () {
            Route::get('/', [StoryController::class, 'index'])->name('index');
            Route::post('/', [StoryController::class, 'store'])->name('store');
            Route::put('{story}/files/{file}', [StoryController::class, 'content'])->where('file', Story::FILE)->name('content');
            Route::post('{story}/publish', [StoryController::class, 'publish'])->name('publish');
            Route::delete('{story}', [StoryController::class, 'destroy'])->name('destroy');
        });

        Route::middleware('throttle:ai')->prefix('ai')->name('ai.')->group(function () {
            Route::post('summary', [AiController::class, 'summary'])->name('summary');
            Route::post('cards', [AiController::class, 'cards'])->name('cards');
            Route::post('diagram', [AiController::class, 'diagram'])->name('diagram');
            Route::post('ask', [AiController::class, 'ask'])->name('ask');
            Route::post('terms', [AiController::class, 'terms'])->name('terms');
            Route::post('translate', [AiController::class, 'translate'])->name('translate');
        });

        Route::get('notebooks', [NotebookController::class, 'index'])->name('notebooks.index');
        Route::post('notebooks', [NotebookController::class, 'store'])->name('notebooks.store');
        Route::get('notebooks-trash', [NotebookController::class, 'trash'])->name('notebooks.trash');
        Route::post('notebooks-trash/{notebook}/restore', [NotebookController::class, 'restore'])->name('notebooks.restore');
        Route::delete('notebooks-trash/{notebook}', [NotebookController::class, 'forceDestroy'])->name('notebooks.force');

        Route::prefix('notebooks/{notebook}')->name('notebooks.')->scopeBindings()->group(function () {
            Route::get('/', [NotebookController::class, 'show'])->name('show');
            Route::patch('/', [NotebookController::class, 'update'])->name('update');
            Route::delete('/', [NotebookController::class, 'destroy'])->name('destroy');
            Route::get('sync', [NotebookController::class, 'sync'])->name('sync');
            Route::post('leave', [NotebookController::class, 'leave'])->name('leave');
            Route::post('transfer', [NotebookController::class, 'transfer'])->name('transfer');
            Route::post('seen', [NotebookController::class, 'seen'])->name('seen');
            Route::get('activity', [ActivityController::class, 'index'])->name('activity');
            Route::put('shelf', [NotebookController::class, 'updateShelf'])->name('shelf');
            Route::get('tapes', [TapeController::class, 'show'])->name('tapes');
            Route::put('tapes', [TapeController::class, 'update'])->name('tapes.update');
            Route::get('study', [StudyController::class, 'show'])->name('study');
            Route::put('study', [StudyController::class, 'update'])->name('study.update');

            Route::get('members', [NotebookController::class, 'members'])->name('members');
            Route::patch('members/{user}', [NotebookController::class, 'updateMember'])->withoutScopedBindings()->name('members.update');
            Route::delete('members/{user}', [NotebookController::class, 'removeMember'])->withoutScopedBindings()->name('members.remove');

            Route::get('invites', [InviteController::class, 'index'])->name('invites.index');
            Route::post('invites', [InviteController::class, 'store'])->name('invites.store');
            Route::delete('invites/{invite}', [InviteController::class, 'destroy'])->name('invites.destroy');

            Route::get('pages', [PageController::class, 'index'])->name('pages.index');
            Route::post('pages', [PageController::class, 'store'])->name('pages.store');
            Route::put('pages/order', [PageController::class, 'reorder'])->name('pages.reorder');
            Route::patch('pages/{page}', [PageController::class, 'update'])->name('pages.update');
            Route::put('pages/{page}/preview', [PageController::class, 'preview'])->name('pages.preview');
            Route::delete('pages/{page}', [PageController::class, 'destroy'])->name('pages.destroy');
            Route::post('pages/{page}/restore', [PageController::class, 'restore'])->withoutScopedBindings()->name('pages.restore');
            Route::get('pages/{page}/snapshots', [SnapshotController::class, 'index'])->name('snapshots.index');
            Route::post('pages/{page}/snapshots', [SnapshotController::class, 'store'])->name('snapshots.store');

            Route::get('ops', [OpController::class, 'index'])->name('ops.index');
            Route::post('ops', [OpController::class, 'store'])->middleware('throttle:ops')->name('ops.store');

            Route::get('assets', [AssetController::class, 'index'])->name('assets.index');
            Route::post('assets', [AssetController::class, 'store'])->middleware('throttle:uploads')->name('assets.store');
            Route::get('assets/{asset}', [AssetController::class, 'show'])->name('assets.show');
            Route::get('assets/{asset}/download', [AssetController::class, 'download'])->name('assets.download');
            Route::delete('assets/{asset}', [AssetController::class, 'destroy'])->name('assets.destroy');

            Route::middleware('throttle:uploads')->group(function () {
                Route::post('uploads', [UploadController::class, 'store'])->name('uploads.store');
                Route::get('uploads/{upload}', [UploadController::class, 'show'])->name('uploads.show');
                Route::put('uploads/{upload}/chunks/{index}', [UploadController::class, 'chunk'])->whereNumber('index')->name('uploads.chunk');
                Route::post('uploads/{upload}/complete', [UploadController::class, 'complete'])->name('uploads.complete');
                Route::delete('uploads/{upload}', [UploadController::class, 'destroy'])->name('uploads.destroy');
            });

            Route::get('recordings', [RecordingController::class, 'index'])->name('recordings.index');
            Route::post('recordings', [RecordingController::class, 'store'])->name('recordings.store');
            Route::get('recordings/{recording}', [RecordingController::class, 'show'])->name('recordings.show');
            Route::patch('recordings/{recording}', [RecordingController::class, 'update'])->name('recordings.update');
            Route::post('recordings/{recording}/marks', [RecordingController::class, 'appendMarks'])->name('recordings.marks');
            Route::post('recordings/{recording}/segments', [RecordingController::class, 'appendSegment'])->name('recordings.segments');
            Route::put('recordings/{recording}/transcript', [RecordingController::class, 'transcript'])->name('recordings.transcript');
            Route::delete('recordings/{recording}', [RecordingController::class, 'destroy'])->name('recordings.destroy');

            Route::get('search', SearchController::class)->name('search');
            Route::get('comments', [CommentController::class, 'index'])->name('comments.index');
            Route::post('comments', [CommentController::class, 'store'])->name('comments.store');
            Route::patch('comments/{comment}', [CommentController::class, 'update'])->name('comments.update');
            Route::delete('comments/{comment}', [CommentController::class, 'destroy'])->name('comments.destroy');
        });
    });
});
