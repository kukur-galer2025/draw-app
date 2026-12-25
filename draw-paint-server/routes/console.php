<?php

use App\Models\Conversion;
use Illuminate\Support\Facades\Schedule;

Schedule::command('collab:compact')->dailyAt('03:10')->withoutOverlapping()->onOneServer();
Schedule::command('collab:prune')->dailyAt('03:40')->withoutOverlapping()->onOneServer();
Schedule::command('sanctum:prune-expired --hours=24')->daily();
Schedule::command('auth:clear-resets')->daily();
// Leftovers: normally the app deletes its document right after downloading the PDF.
Schedule::call(fn () => Conversion::where('created_at', '<', now()->subHours(config('collab.convert.keep_hours')))->get()->each->delete())
    ->name('conversions-prune')->hourly();
