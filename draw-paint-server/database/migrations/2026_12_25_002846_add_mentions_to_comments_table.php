<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /** Members mentioned with @name in the comment: [{id, name}], used by clients to highlight them. */
    public function up(): void
    {
        Schema::table('comments', function (Blueprint $table) {
            $table->json('mentions')->nullable()->after('body');
        });
    }

    public function down(): void
    {
        Schema::table('comments', function (Blueprint $table) {
            $table->dropColumn('mentions');
        });
    }
};
