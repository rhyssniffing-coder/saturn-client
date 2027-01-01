# Saturn online: leaderboard and configs

A small Cloudflare Worker that ranks players by their Star Catcher points and keeps the configs they put online. It fits in Cloudflare's free plan.

1. Make a free account at https://dash.cloudflare.com/sign-up
2. Start `deploy.bat`. It signs in to Cloudflare in your browser and puts the worker online.
3. Put the address it prints (`https://saturn-leaderboard.<name>.workers.dev`) in
   `src/main/resources/assets/saturnclient/leaderboard.txt` and build the mod. While that file is empty, the mod shows
   only the player's own points and configs, and connects to nothing.

After a change to these files, start `deploy.bat` again. Scores and configs stay.

## What it stores

Leaderboard: for every player who has caught a star or played a Gamble round: account id, name, points, best streak, stars
caught, Gamble rounds played and the time. The mod sends this by itself. Saturn 1.0 still asks first and can delete it with
"Leave the leaderboard"; newer versions have no such button, so remove players who ask for it with the commands below.

Configs: account id, name, the config, its title, description and tags, and whether it is public or private. Public ones can be read by
everyone. Private ones are only given to the account that made them, but whoever runs this worker can read them in
Cloudflare. A player can have 20. Which accounts loaded a config is
stored too, so that each one counts once. Removing a config deletes it and that list; the account id and name go within an hour or so after that,
the next time someone saves a config.

Themes: account id, name, the colors and choices, its title and, if it has one, the background picture. Everyone can see them. A player can
share 10. Which accounts loaded or reported a theme is stored too. Taking a theme off deletes all of that, unless it was hidden after reports:
then it stays, invisible, until you remove it.

## What it checks

Mojang gives every signed-in account a key for signed chat. The mod signs scores with it, so nobody can post under
someone else's name. Points are counted on the player's own computer, so a player who changes the mod can still send
false points. The board shows their points now, so Gamble losses lower them. The worker refuses impossible numbers, and you can remove players:

    npx wrangler@4 secret put ADMIN_TOKEN
    curl -X POST https://<address>/admin -H "X-Saturn-Token: <token>" -d "{\"action\":\"block\",\"name\":\"Player\"}"

Actions: `remove` (the score comes back when the player earns more points), `block` (removes the score and all configs and keeps the player off) and `unblock`. To take down one
config, send `{"action":"remove-config","id":"<id>"}`; the ids are in `https://<address>/configs`.

Themes with a picture need an eye on them, because nobody checks what a picture shows before it is online. Players can report a theme, and
three reports from different accounts hide it. `{"action":"hidden-themes"}` lists the hidden ones, `{"action":"restore-theme","id":"<id>"}` shows one again and
`{"action":"remove-theme","id":"<id>"}` deletes one, reported or not. The ids of the visible ones are in `https://<address>/themes`.

Configs are rebuilt from the parts that are allowed: module names, switches, numbers, colours, choices, keybinds,
HUD places and the look of an own theme. Anything else is refused, and the mod checks all of it again before it loads a config.
