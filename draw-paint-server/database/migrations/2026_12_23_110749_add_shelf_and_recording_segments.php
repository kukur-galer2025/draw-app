<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * `notebook_members.shelf`: each member's own favorite / folder / tags, synced across their devices.
     * `recordings.segments`: audio pieces uploaded while a recording is still running.
     */
    public function up(): void
    {
        Schema::table('notebook_members', function (Blueprint $t) {
            $t->json('shelf')->nullable()->after('last_active_at');
        });

        Schema::table('recordings', function (Blueprint $t) {
            $t->json('segments')->nullable()->after('marks');
        });
    }

    public function down(): void
    {
        Schema::table('notebook_members', function (Blueprint $t) {
            $t->dropColumn('shelf');
        });

        Schema::table('recordings', function (Blueprint $t) {
            $t->dropColumn('segments');
        });
    }
};
