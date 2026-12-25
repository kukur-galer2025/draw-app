<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Flashcard reviews per device per day: days = {"2026-12-25": [reviewed, remembered]}.
     * Each device only writes its own row, so two devices can never overwrite each other.
     */
    public function up(): void
    {
        Schema::create('study_logs', function (Blueprint $table) {
            $table->id();
            $table->foreignId('user_id')->constrained()->cascadeOnDelete();
            $table->string('device', 64);
            $table->json('days');
            $table->timestamps();
            $table->unique(['user_id', 'device']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('study_logs');
    }
};
