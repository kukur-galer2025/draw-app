<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Notebook tabs the user has open in the app (cloud notebook ids, in order), synced between
     * their devices. The newest `open_tabs_updated_at` wins.
     */
    public function up(): void
    {
        Schema::table('users', function (Blueprint $t) {
            $t->json('open_tabs')->nullable();
            $t->unsignedBigInteger('open_tabs_updated_at')->default(0);
        });
    }

    public function down(): void
    {
        Schema::table('users', function (Blueprint $t) {
            $t->dropColumn(['open_tabs', 'open_tabs_updated_at']);
        });
    }
};
