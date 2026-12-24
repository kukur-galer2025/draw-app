<?php

use Illuminate\Support\Facades\Schedule;

Schedule::command('collab:compact')->dailyAt('03:10')->withoutOverlapping()->onOneServer();
Schedule::command('collab:prune')->dailyAt('03:40')->withoutOverlapping()->onOneServer();
Schedule::command('sanctum:prune-expired --hours=24')->daily();
Schedule::command('auth:clear-resets')->daily();
