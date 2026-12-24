<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Each member's own study data (flashcards, exam dates, marked moments in recordings), synced
     * across their devices only. `study_version` rises on every save; devices merge, then save
     * against the version they merged with.
     */
    public function up(): void
    {
        Schema::table('notebook_members', function (Blueprint $t) {
            $t->json('study')->nullable()->after('tapes_updated_at');
            $t->unsignedBigInteger('study_version')->default(0)->after('study');
        });
    }

    public function down(): void
    {
        Schema::table('notebook_members', function (Blueprint $t) {
            $t->dropColumn(['study', 'study_version']);
        });
    }
};
