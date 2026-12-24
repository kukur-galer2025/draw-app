<?php

namespace Database\Factories;

use App\Models\Comment;
use App\Models\Page;
use App\Models\User;
use Illuminate\Database\Eloquent\Factories\Factory;

/**
 * @extends Factory<Comment>
 */
class CommentFactory extends Factory
{
    /**
     * Define the model's default state: a root comment. Notebooks have no factory, so pass
     * the page with [onPage] (or `notebook_id` and `page_id` directly).
     *
     * @return array<string, mixed>
     */
    public function definition(): array
    {
        return [
            'user_id' => User::factory(),
            'body' => fake()->sentence(),
            'x' => fake()->numberBetween(0, 1600),
            'y' => fake()->numberBetween(0, 2300),
        ];
    }

    public function onPage(Page $page): static
    {
        return $this->state(fn () => ['notebook_id' => $page->notebook_id, 'page_id' => $page->id]);
    }

    /** A reply to [parent]: same notebook and page, no position. */
    public function replyTo(Comment $parent): static
    {
        return $this->state(fn () => [
            'notebook_id' => $parent->notebook_id,
            'page_id' => $parent->page_id,
            'parent_id' => $parent->id,
            'x' => null,
            'y' => null,
        ]);
    }

    public function resolved(): static
    {
        return $this->state(fn () => ['resolved_at' => now()]);
    }
}
