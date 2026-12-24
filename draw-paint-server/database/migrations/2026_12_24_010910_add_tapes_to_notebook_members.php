<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Each member's own study tapes (boxes covering answers), synced across their devices only.
     * Kept apart from `shelf` because they can be large and the notebook list only needs the timestamp.
     */
    public function up(): void
    {
        Schema::table('notebook_members', function (Blueprint $t) {
            $t->json('tapes')->nullable()->after('shelf');
            $t->unsignedBigInteger('tapes_updated_at')->default(0)->after('tapes');
        });
    }

    public function down(): void
    {
        Schema::table('notebook_members', function (Blueprint $t) {
            $t->dropColumn(['tapes', 'tapes_updated_at']);
        });
    }
};
