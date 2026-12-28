<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /** The pages this one replaced when it was turned, newest first: [{from, turn}]. */
    public function up(): void
    {
        Schema::table('pages', fn (Blueprint $t) => $t->json('turned')->nullable());
    }

    public function down(): void
    {
        Schema::table('pages', fn (Blueprint $t) => $t->dropColumn('turned'));
    }
};
