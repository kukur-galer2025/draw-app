<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    /**
     * Rendered image of the page for the web viewer: {asset_id, width, height, updated_at}.
     * Width and height are the page size in pixels, so recording mark boxes can be scaled.
     */
    public function up(): void
    {
        Schema::table('pages', function (Blueprint $table) {
            $table->json('preview')->nullable()->after('ops_floor');
        });
    }

    public function down(): void
    {
        Schema::table('pages', function (Blueprint $table) {
            $table->dropColumn('preview');
        });
    }
};
