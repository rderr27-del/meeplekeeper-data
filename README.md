# meeplekeeper-data

Lists for the **Meeple Keeper** Android app (a personal board game tracker), published with GitHub Pages at
https://rderr27-del.github.io/meeplekeeper-data/.

- `docs/rankings.json`: BoardGameGeek's top 100 board games of all time and the top 10 of every year since 1970
  (base games only), with each game's BGG rank, name, year, geek rating and small cover link.
- `docs/conventions.json`: board game conventions open to the public (business / industry-only trade shows are left
  out), each with name, size (`major` or `minor`), start and end day, city, country, venue, website, whether the
  dates are confirmed, and a short description. Ended conventions stay until the next edit; the app hides them.

Game information from [BoardGameGeek](https://boardgamegeek.com). Only these small lists are published here,
never BGG's rankings file itself.

## Refreshing the rankings

BGG offers its rankings file at https://boardgamegeek.com/data_dumps/bg_ranks to signed-in users of an approved
application (it doesn't accept the app token for this yet), so the refresh is done by hand:

1. Sign in to BGG, open that page and download the ZIP; unzip `boardgames_ranks.csv`.
2. With the app's BGG token in `BGG_TOKEN` (for cover links; never committed):
   `java tools/BuildRankings.java <path>/boardgames_ranks.csv docs <date of the file, YYYY-MM-DD>`
3. Commit `docs/rankings.json` and push. The app picks it up within a day.

## Updating the conventions

`docs/conventions.json` is edited by hand (or by Claude): check each convention's official site for next
year's dates, replace ended ones with their next edition, set `updated` to the day checked, commit and push. The app
checks for a newer copy once a week. To add a minor convention, give it `"size": "minor"`; the app then shows
All / Major / Minor chips. Fields the app doesn't know are ignored, so the file can grow.
