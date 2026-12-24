<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Searchable text of a page (imported PDF text and recognised handwriting), sent by the app
     * together with the preview image so the web viewer can search.
     */
    public function up(): void
    {
        Schema::table('pages', function (Blueprint $table) {
            $table->json('text')->nullable()->after('preview');
        });
    }

    public function down(): void
    {
        Schema::table('pages', function (Blueprint $table) {
            $table->dropColumn('text');
        });
    }
};
