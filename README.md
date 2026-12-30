# RiderNav

An Android navigation app for riding a moped in Stockholm, built because Google Maps kept sending me the wrong way.

I delivered food by moped. Google Maps took me through parks, where I disturbed people, onto paths where only bicycles are allowed, and into passages too narrow for a moped. And when I got to the street, I couldn't see the building numbers on the map while riding, so finding the right door was the hard part.

So I built my own app around how a delivery works: get the address, find a sensible way there, and stop at the right door.

<p>
  <img src="screenshots/ride.png" width="240" alt="Riding with building numbers, restaurants and shops on the map">
  <img src="screenshots/last-stretch.png" width="240" alt="Near the destination, with the last 24 metres to the door as a dotted line">
  <img src="screenshots/night.png" width="240" alt="The night map">
</p>

Practice rides on Södermalm with simulated GPS: building numbers and restaurants along the way, the last 24 m to the door as a dotted line, and the night map.

<p>
  <img src="screenshots/routes.png" width="240" alt="Two routes with time and distance">
  <img src="screenshots/search.png" width="240" alt="Businesses registered at the address you type">
  <img src="screenshots/settings.png" width="240" alt="Zoom, follow distance, map style, turn vibration and gravel">
</p>

Choosing between routes, searching an address and the businesses registered there, and the controls.

## The map tells you where you are

- **Building numbers** on the houses while you ride
- **Restaurants by name** in their own colour, plus shops, hotels and other places
- Green cycle tracks and clear zebra crossings, with car traffic colours hidden
- Street names stay readable, because the route is drawn under them
- A night map that switches on at sunset

## Getting the address in

- **Paste & go:** copy an address, tap the shortcut or the quick settings tile, and the ride starts
- Opens addresses and links from other apps: Google Maps, Waze, `geo:` links or plain text
- If a new address arrives during a ride, you choose: go now, or after this stop
- When an app sends only a point, the route goes to that exact point. The nearest address is shown as "Near ..." if it isn't really the same place
- Search by address or by name, nearest first. If a business is registered at the address, you can pick its real location instead of the edge of the plot
- Voice input, recent addresses and saved places, such as where the moped is parked

## Picking the way

It starts from Mapbox's cycling routes and corrects them:

- **Cycle track beside the road.** If the route rides on the road while a cycle track runs next to it, it moves onto the track, as long as that costs at most a minute and adds no U-turns.
- **Path closed ahead.** One tap marks the next stretch as closed until midnight. The app tries ways around it in eight directions and picks the best clear one; every U-turn counts as five extra minutes. Ride through a closed path, or tap it, and it is open again.
- **Cross here.** When a route makes a long loop just to reach the other side of the road, it finds a pedestrian crossing, shows the way on foot and how many minutes it saves, and buzzes three times before you get there.
- **A fresh start.** Each route is planned from a new GPS fix, not from the last drop-off, and goes the way you are already riding.
- Other routes stay on the map, faded, with "+3 min" style labels. Tap one to take it.
- No ferries, and an option to avoid gravel in winter.

## While riding

- The next turn in large text, and the one after it when they come close together
- **Turns you can feel:** one buzz about 100 m before and two at the turn, even in silent mode
- Voice guidance that can be muted with one tap
- A speed bubble that turns orange from 26 km/h, just above the 25 km/h limit for this kind of moped
- A steady map that looks ahead through curves, zooms with your speed and keeps you low on the screen, so you see more of the road
- The arrow and the map turn around when you ride the other way
- Look around the map with gloves on, and it follows you again after 50, 100 or 200 m
- The part you have ridden disappears behind you
- A small floating window with the next turn when you open another app

## At the door

- The destination building is filled in red once the map stands still
- The entrance is marked when it is on the map
- When the bike route stops short, for example at a car park, the last stretch is drawn as a dotted line with its length
- The trip closes by itself after five seconds, or the next stop starts

## Also

- An offline map of Stockholm with rerouting, for when there is no signal
- A practice ride with simulated GPS at 1x, 2x or 4x, to try a route from home

## What it doesn't do yet

- Routing is still built on bicycle routes. There is no true moped profile, so a pedestrian street or footpath can still slip through.
- Address search covers Sweden only, and the offline map covers greater Stockholm.
- It doesn't learn from rides. I record my own, and `tools/route_qa.py` compares what the app suggested with what I rode. Using that to improve the routes is the next step.

## Your data

I don't collect anything. There is no account and no server of mine.

- **Rides stay on your phone.** Stable keeps a small trip log to look into a bad route: the route, your position on it every two seconds, and errors. Lab, the edition I ride with myself, also records raw GPS and sensors so I can improve the routes later.
- **They are left out of Android's backup** and don't follow you to a new phone.
- **They only leave the phone if you send them**, with the button in the controls. Uninstalling the app deletes them.
- **Maps, search and routes come from Mapbox**, so Mapbox gets your searches, and the start and destination of each route. Its SDK can also send usage data under [Mapbox's own privacy policy](https://www.mapbox.com/legal/privacy).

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

   Stable is the normal app. Lab is the one I use to collect my own rides.

3. Run the tests with `./gradlew testStableDebugUnitTest`.

## License

All rights reserved. You are welcome to read the code. To use any of it, ask me first, and credit me if I say yes. See [LICENSE](LICENSE).
