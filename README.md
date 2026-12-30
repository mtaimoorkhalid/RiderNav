# RiderNav

I was working as a food courier in Stockholm, delivering on a moped, and I was using Google Maps. It was not that good for a moped. It took me through parks where I was disturbing people, through narrow paths, and to places where only bicycles are allowed and mopeds are not.

The other problem was the building numbers. Orders go to home addresses, so I get a street and a number, but Google Maps did not show me the numbers while I was riding. I reached the street and then I had to look for the right building.

So I made my own navigation app for this.

<p>
  <img src="screenshots/ride.png" width="240" alt="Riding with building numbers, restaurants and shops on the map">
  <img src="screenshots/last-stretch.png" width="240" alt="Close to the destination, the last 24 metres shown as a dotted line">
  <img src="screenshots/night.png" width="240" alt="Night map">
</p>

These are practice rides with fake GPS, so you can see the app without me riding.

## Building numbers and names on the map

This is in the app since the first version. You see the building numbers while you are riding, and the restaurants, shops and hotels have their names on the map. Restaurants have their own colour because that is where I pick up the food.

When you arrive, the building turns red once the map stops moving, and if the map knows where the entrance is, it shows that too.

## Better paths

The app uses Mapbox for the routes, and Mapbox already avoids a lot of the bad paths. Where it doesn't, I added features to teach it.

- Sometimes the route is on the road but there is a cycle track right next to it. The app checks the map and moves the route to the cycle track, if it doesn't take more than one extra minute.
- Sometimes a path is closed because of construction. Then I press one button and the app finds another way around it. It remembers the closed path until midnight.
- Sometimes the route goes all the way to the next junction and comes back, only because the address is on the other side of the road. The app finds a pedestrian crossing where you can walk the moped over, and tells you how many minutes you save.
- Some places, like the car park at a McDonald's, are not in the bike routes, so the route just stops on the other side of the road. The app draws the last part for you.
- If you see another route on the map that you like more, just tap it.
- It never takes a ferry, and in winter you can turn off gravel paths.

<p>
  <img src="screenshots/routes.png" width="240" alt="Two routes with time and distance">
  <img src="screenshots/search.png" width="240" alt="Businesses at the address you search for">
  <img src="screenshots/settings.png" width="240" alt="Settings for zoom, map style, vibration and gravel">
</p>

## Getting the address

On a moped you don't want to type. I copy the address, press "Paste & go", and it starts. You can also open an address straight from another app, like a Google Maps or Waze link. If a new order comes while you are riding, it asks if you want to go there now or after this stop.

Uber only sends a point on the map and not the address. At first the app went to the closest address, and that could be on the wrong side of the road. Now it goes to the exact point.

You can also save places. I use it for where my moped is parked.

## Small things that help me on the road

- The phone vibrates once before a turn and twice at the turn, also in silent mode, so I don't have to look at the screen all the time.
- It shows my speed, and it turns orange from 26 km/h because this kind of moped is limited to 25.
- I ride with gloves, so if I move the map it comes back to me by itself after 100 m. You can change the distance.
- It shows two turns when the second one comes right after the first.
- If I turn around, the arrow and the map turn around with me.
- When I open another app, the ride stays in a small window on top.
- The map gets dark after sunset.
- The trip closes by itself after I arrive.
- You can download the map of Stockholm and ride without internet. You need internet to search for a new address.
- There is a practice mode where you can try a route from home.

## What is not good yet

The routes are still made for bicycles, because Mapbox doesn't have routes for mopeds. So sometimes it can still take you through a park or a walking path. I have not solved that fully.

I also recorded my own rides, to compare what the app told me with the way I really went. The scripts for that are in `tools/`. I want to use this data to make the routes better, but I have not done that yet.

The search only works in Sweden, and the offline map is only for Stockholm.

## Your data

I don't collect any data from you. The app has no account and no server.

It saves a small log of your trips on your own phone: the route, where you were on it, and errors. I use mine to find out why a route was bad. It is not included in the Android backup, and it only leaves your phone if you send it yourself. If you delete the app, it is gone.

The maps, search and routes come from Mapbox, so Mapbox gets what you search for and where your route starts and ends. Their app kit can also send them usage data. You can read about that in [their privacy policy](https://www.mapbox.com/legal/privacy).

## How to run it

It is written in Kotlin with Jetpack Compose and the Mapbox Navigation SDK. You need Android Studio, a phone with Android 8 or newer, and a token from [Mapbox](https://www.mapbox.com/).

Put the token in `local.properties`:

```
MAPBOX_ACCESS_TOKEN=your_token
```

Then install it:

```
./gradlew installStableDebug
```

There is also a Lab version (`installLabDebug`). That is the one I ride with, and it records more, like raw GPS, so I can improve the routes.

To run the tests:

```
./gradlew testStableDebugUnitTest
```

The code is in `app/src/main/java/com/example/ridernav`. The routes are in `navigation/`, address search is in `search/`, the map is in `map/`, the screens are in `ui/`, and the ride log is in `recording/`.

## License

You're welcome to read the code and learn from it. If you'd like to use it in your own project, please send me a message first. I'm happy to hear from you. The details are in the [LICENSE](LICENSE) file.
