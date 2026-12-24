<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /** Speech transcript made on a device: {updated_at, language, segments: [{start_ms, end_ms, text}]}. */
    public function up(): void
    {
        Schema::table('recordings', function (Blueprint $table) {
            $table->json('transcript')->nullable()->after('segments');
        });
    }

    public function down(): void
    {
        Schema::table('recordings', function (Blueprint $table) {
            $table->dropColumn('transcript');
        });
    }
};
