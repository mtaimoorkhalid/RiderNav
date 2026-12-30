# RiderNav

An Android navigation app for riding a moped in Stockholm, built because Google Maps kept sending me the wrong way.

I worked as a food courier on a moped. Google Maps took me through parks, where I disturbed people, onto paths where only bicycles are allowed, and into passages too narrow for a moped. RiderNav is my own app for getting to the door without those awkward paths.

<p>
  <img src="screenshots/routes.png" width="240" alt="Two routes to the same address, with time and distance">
  <img src="screenshots/ride.png" width="240" alt="During a ride: next turn, the one after it, speed and arrival time">
  <img src="screenshots/settings.png" width="240" alt="Offline map, closed paths and ride settings">
</p>

Choosing a route, a practice ride with simulated GPS, and the controls with two streets marked closed.

## How it picks a route

It starts from Mapbox's cycling routes and corrects them:

- **Cycle track beside the road.** If a route rides on the road while a cycle track runs next to it, RiderNav finds the track in the map data and moves the route onto it, as long as that costs at most a minute and adds no U-turns.
- **Path closed ahead.** One tap marks the next stretch as closed for the day. The app tries routes through points all around the closure and picks the best clear one; every U-turn counts as five extra minutes. Ride through a closed path and it is opened again.
- **Cross here.** When a route makes a long loop just to reach the other side of a road, it looks for a pedestrian crossing and shows how much time walking the moped over would save.
- **The last stretch.** When the bike route stops short of the address, it draws the way in by road.
- **Starts the way you are facing.** Each route is planned from a fresh GPS fix and the direction you are riding.
- **No ferries**, and an option to avoid gravel in winter.

## Made for deliveries

- Paste & go: copy an address, tap the shortcut or the quick settings tile, and the ride starts
- Opens addresses and map links shared from other apps, and queues the next one during a ride
- Shrinks to a small floating window when you switch to another app
- Voice, a vibration before turns, and a speed bubble that turns orange from 26 km/h
- Tap a faded route to switch to it
- Saved places, a night map after sunset, and an offline map of Stockholm
- Practice ride with simulated GPS, to try a route from the sofa

## What it doesn't do yet

- Routing is still built on bicycle routes. There is no true moped profile, so a pedestrian street or footpath can still slip through.
- Address search covers Sweden only, and the offline map covers greater Stockholm.
- The Lab edition records my own rides on the phone, and `tools/route_qa.py` compares what the app suggested with what I rode. Using that to improve the routes is the next step; it isn't built.

## Code

Kotlin, Jetpack Compose and the Mapbox Navigation SDK.

| Folder | What is in it |
| --- | --- |
| `navigation/` | Route planning, detours, cycle tracks, crossings, voice and vibration |
| `search/` | Address search, shared links, saved places |
| `map/` | The map, its layers and camera, offline download |
| `recording/` | App log and ride recorder |
| `ui/` | Compose screens |
| `tools/` | Python scripts that check recorded rides |

`RiderViewModel` holds the state of a ride, so it survives screen rotation and the floating window.

## Run it

You need Android Studio, a phone with Android 8 or later, and a [Mapbox](https://www.mapbox.com/) access token.

1. Add the token to `local.properties`:

   ```
   MAPBOX_ACCESS_TOKEN=your_token
   ```

2. Install one of the two editions:

   ```
   ./gradlew installStableDebug
   ./gradlew installLabDebug
   ```

   Stable is the normal app. Lab also records rides, on the phone only, until you export them.

3. Run the tests with `./gradlew testStableDebugUnitTest`.

## License

All rights reserved. You are welcome to read the code. To use any of it, ask me first, and credit me if I say yes. See [LICENSE](LICENSE).
