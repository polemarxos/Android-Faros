# Changes

## 1.23.2
- Power cuts: HEDNO shows 8 cuts a page and only the first page was read (Attica had 67 cuts, the app showed 8) → all pages are read now
- HEDNO's free-text locations ("ΕΠΗΡΕΑΖΟΝΤΑΙ ΟΙ ΠΑΡΟΧΕΣ …") are no longer looked up as a street (they stay at the municipality's centre)
- Water: area names with their accents ("Αθήνα · Αμπελόκηποι", not "Αθηνα · Αμπελοκηποι")
- Cut notifications have their own tag, so they never replace a quake or fire notification
- The geocoder answers kept on the phone are capped (600)

## 1.23.1
- Water cuts in Thessaloniki too: EYATH's public list (the JSON behind its customer portal), with estimated start/end, streets and planned/unplanned; asked when you or one of your areas is in the Thessaloniki prefecture
- Store screenshots updated (Home with the new tile)

## 1.23.0
- New section "Ηλεκτροδότηση / Υδροδότηση" (Home tile "Ρεύμα / Νερό"): HEDNO's planned power cuts (all of Greece, the prefectures of your place and areas) and EYDAP's water cuts (Attica), near you and your areas, grouped Today / Tomorrow / Later, with a filter All / Power / Water
- New map layer: amber bolt for power, blue drop for water; the pin sits on the street when the phone's geocoder finds it, otherwise at the municipality's centre
- Notifications for cuts near you or your areas: power the evening before (up to 20 h) and 2 hours before, water as soon as it is announced; two switches in Settings
- tools/power_areas.py builds the list of HEDNO prefectures and municipalities with map points (assets/power_areas.json)

## 1.22.3
- Pharmacies and hospitals: on phones or networks where vrisko.gr refuses the app's in-page requests (HTTP 403) but opens its pages normally, the app now opens each page itself in its hidden browser and reads it from there

## 1.22.2
- Earthquakes are described from the nearest well-known city (54 cities), not the nearest village: "87 km ΝΔ από Κω" instead of "57 km ΝΔ από Κέφαλος"; city names in the right Greek form after "από"

## 1.22.1
- Instant earthquake alerts follow the source chosen in Settings: University of Athens (topic faros_q_uoa, new on the server) or EMSC (faros_q). The server helper must be reinstalled once to send the University of Athens alerts

## 1.22.0
- Earthquakes: new source, the Seismological Laboratory of the University of Athens (default; last 2 days from its map page, the rest of the week from its catalogue). EMSC can be chosen in Settings → Earthquakes → Earthquake source. Plain HTTP is allowed only for that site (it has no HTTPS)
- One colour scale by magnitude in the list and on the map: under 3 grey, 3–4 amber, 4–5 orange, 5+ red; the number is in every circle
- Filters "All", "≥ 3", "≥ 4", "≥ 5" (default ≥ 3); the choice is kept and the map shows the same earthquakes
- Earthquakes of the last 24 hours blink on the map with an outline
- "3 hours ago (01:48)": the time in Greece next to how long ago, in the list, on the map card and in the widget (the day too when it was not today)
- The same earthquake from two sources (app and instant alerts) is notified once

## 1.21.0
- Pharmacy areas: each area's point is now where its own pharmacies are (median of up to 6 of them on vrisko's maps; the town's map point only settles pharmacies that disagree) — 375 of 379 areas, the other 4 have no pharmacy position yet
- The area list is rebuilt every week (workflow "Pharmacy areas") and the app downloads it once a week, so changes reach phones without a new version

## 1.20.1
- Pharmacies: with the automatic area off, nearby areas are searched around the first area you added (shown as "+ N nearby" on it)
- Area list checked against the real positions of each area's pharmacies: 369 of 374 were right, 5 fixed (Λεωνίδι, Τραγανό, Παραλία Πατρών, Καστελλάνοι Μέσης, Πευκοχώρι); areas vrisko lists only on some days are kept

## 1.20.0
- Pharmacies: when fewer than 5 are open in your area, the nearest areas are added, from the closest outwards (up to 10 areas, 60 km), so a village or island still gets results; the area chip shows "+ N nearby"
- New bundled list of all vrisko.gr pharmacy areas with map points (tools/pharmacy_areas.py, refreshed monthly)

## 1.19.0
- Beach wind and sea are downloaded only when the beaches are on screen (Beaches page or the beaches map layer), not at every refresh (about 6–7 MB less each time)
- Open-Meteo "too many requests" (HTTP 429): the app waits and tries again instead of failing (snow, beaches)
- A second refresh started a few seconds after the first is skipped
- The Blue Flag beach list now lives in this repo (data/beaches.json, weekly "Beach list" workflow), no longer in Aigialos

## 1.18.1
- Fire notifications are clearly described as being only for high-intensity wildfires
- "Hide small spots" removed from Settings (it stays on the Fires page)

## 1.18.0
- Earthquake and fire alerts are for all of Greece by default (fires now have an "All of Greece" choice; the old defaults 200 km / 30 km switch to it once)
- Settings: distance choices wrap onto a second line instead of scrolling sideways
- Map: tap the layer name (top left) to pick a layer; the extra Layers button and the fire-count bar are gone

## 1.17.0
- Beaches: the suggestion knows which way each beach looks out to sea. Wind from the land keeps the water by the beach calm, wind from the sea brings waves onto it; the beach page says which way the beach faces and where the wind comes from, with "Wind from land" / "Waves on the shore" chips (directions worked out from Natural Earth coastlines, tools/beach_facing.py)
- Beaches: favourites with a red heart in the list and on the beach page; favourites come first in the list
- Map: the row of layer buttons is replaced by the current layer's name and a Layers button that opens all eight layers at once

## 1.16.0
- Beaches, "When will you go?": Now, or pick any day of the coming week and an hour (wind and sea forecast now covers 7 days)
- Beaches, "How far?": 20 km (now the default), 50 km, or any distance from 5 to 300 km or all of Greece
- Beach list: a button that opens the map with all the beaches
- The Map tile always opens the map where you are now

## 1.15.0
- No bottom bar any more: Home shows all 12 sections as icons, three in a row (Pharmacies, Hospitals, Weather, Earthquakes, Fires, Cameras, Beaches, Fuel, Snow, Strikes, Map, Preparedness), white icons on coloured rounded squares, with a number on Weather, Earthquakes, Fires and Strikes when something concerns you
- "Dangers" is gone: Weather, Earthquakes and Fires are sections of their own; Preparedness ("I'm OK", the guide, emergency numbers) too
- Every page has Back to Home (the guide goes back to Preparedness, a beach's page to the beach list)

## 1.14.0
- New Home page: eight tiles, always shown, two in a row: nearest open pharmacy, hospital on duty, weather warnings, strong fires near you, earthquakes, strikes, best beach now and snow near you; tiles with a warning take its colour. Tap a tile to open its page
- New bottom bar: Home, Health, Dangers, Map, Cameras, More. "More" lists Beaches, Fuel, Snow, Strikes and the preparedness guide, each with what is inside
- Beaches (from the Aigialos app): 616 Blue Flag beaches with wind, gusts, waves and sea temperature now and over the next hours, a suggestion of where to go (now, in 3 hours, tomorrow) within the distance you choose, a searchable list and a page for each beach; also a Beaches layer on the map with the Beaufort of each beach. The beach list updates by itself once a day
- Back goes from a page of "More" to "More", and from the other tabs to Home

## 1.13.0
- Fires: one icon for every fire (white flame on a filled circle). Small spots: very light yellow at 2 MW → light amber at 9 MW; strong fires: orange at 10 MW → red → deep red at 300+ MW
- Map: every fire dot has a white flame inside; small spots 22 dp so they are easy to see, strong ones 24 → 36 dp by MW
- Small spots are hidden by default (switch "Hide small spots" in the Fires list and in Settings)

## 1.12.0
- Cameras: the YouTube tab is gone again; the Cameras tab now has three sections by provider (YouTube, mountains and ski resorts, Windy), each with its own icon and colour that the map uses too: YouTube red play, Windy blue camera, mountains green landscape (grey when off air)
- YouTube list leaves out shows that switch between many cameras (Snow Report TV)

## 1.11.0
- Fires: small spots are one quiet grey (list and map); strong fires go 10 MW orange → 25 → 50 → 100 → 300+ MW deep red; on the map every spot takes the colour and size of its whole fire
- New YouTube tab (8th tab) with the Greek webcams live on YouTube, nearest first, showing their place and channel; the Cameras tab keeps the mountain streams and Windy
- Better YouTube checks: really on air, public, not blocked in Greece, not news/music/church/games, not about another country; geotag first, else the town in the title made exact with OpenStreetMap; streams from the last run checked again; cams/youtube_fix.json to hide or place a stream by hand

## 1.10.0
- Cameras: webcams from all over Greece that are live on YouTube now, playing right inside Faros with YouTube's own player; the list (cams/youtube.json) is refreshed every 3 hours by GitHub Actions and keeps only streams that are live and allowed to be embedded
- Windy cameras: "Live" and "Time-lapse" now play inside Faros (Windy's own embeddable player) instead of opening the site; the whole list of Greek Windy cameras is shown, not only the nearest 40

## 1.9.2
- Fires: small spots get an outlined flame (they can also be factory heat, not only fields); new switch "Hide small spots" in the Fires list and in Settings, which also hides them on the map

## 1.9.1
- Fires: the icon gets redder the more powerful the fire (MW); small spots (under 10 MW, usually field or pruning burning) get a grass icon and the note "likely field burning"
- Fire notifications only for strong fires (10 MW or more, or 3+ spots together, or high confidence). A small spot that grows into a real fire still alerts

## 1.9.0
- Cameras: live video from mountains and ski resorts (35+ streams listed by snowreport.gr), on air first and nearest first, on the map as red ▶ marks; "Live" opens the stream inside Faros. The list lives in the repo (cams/live.json) and updates itself every hour, so streams that start, stop or move are followed without a new version
- Fires: "What is burning" now comes from the EU land-cover map (CORINE), which answers in under a second; the OpenStreetMap servers were too slow and left "looking…" for ever. If it cannot find out, it says so

## 1.8.3
- Fires: only spots the satellites saw in the last 24 hours are shown and counted (older ones in NASA's files were showing as "2 days ago")
- Strikes: alerts for every strike, always; the switches and the Transport filter are gone

## 1.8.2
- Snow map: the explanation box is gone
- Cameras: they are still pictures every few minutes, not live video, and the app now says so: it shows when the picture was taken, refreshes it every minute while open, has a Time-lapse button, and a Live button only for the few cameras that really stream

## 1.8.1
- Closed roads removed (the police bulletins also showed old events); the app is small again
- Snow and Cameras are now two separate tabs in the bottom bar
- Snow on the map is much easier to see: strong blue squares with the centimetres written on them, and a note that explains them

## 1.8.0
- Health: pharmacies and hospitals are now one tab with two sub-tabs
- New Roads tab: closed roads, traffic bans, chains and ships not sailing from the Hellenic Police bad-weather bulletin, nearest first; snow on the ground and new snow in the next 24 hours (Open-Meteo); webcams (Windy, needs a free key)
- Map: new layers for closed roads, snow and cameras

## 1.7.3
- Strikes: the "Alerts for all strikes" switch (schools, hospitals, public sector and others, not only transport) is now also in the Strikes tab, under the alerts note; the source note no longer talks only about transport

## 1.7.2
- Updates: Faros now looks for a new version every time it is opened or brought back to the screen (at most once an hour), not once a day; a failed check is tried again next time

## 1.7.1
- Fires: the fire news box and the News button are gone (the news search also brought stories about night clubs and singers). "What is burning" stays

## 1.7.0
- Fires: each fire now says what is probably burning there (forest, scrub, fields, olive grove, near houses, industrial area…), from OpenStreetMap at the satellite spot; fire notifications say it too
- Fires: a Fire news box with the latest Greek fire news (also house and building fires that satellites do not see); tap a story to read it
- Fires: a News button on each fire shows the news for the town next to it

## 1.6.1
- Updates: Faros now checks GitHub for a new version by itself once a day when it opens, and shows the update window only when there is one (Settings → Check for updates still works any time)

## 1.6.0
- Fuel: the fuelGR map now opens inside Faros through Chrome (the plain in-app view left fuelGR's map with no height). It opens as soon as you pick the tab, in Faros' colours; × brings you back, and a button opens it again

## 1.5.4
- Fuel: the fuelGR map came with height 0 inside the app. If so, the app now tells the page its size again and, if that is not enough, gives the map the full height; the Debug log shows the page's own height rules and what helped

## 1.5.3
- Fuel: the map page arrived without its look and its scripts (map height 0). The app now checks for this, loads the page once more, and the Debug log shows what the site sent for its style file

## 1.5.2
- Fuel: the Debug log also records the map's size, tiles and stations on the page, any window covering it, the location request, and whether the screen area is drawn white

## 1.5.1
- Fuel: the Debug log now records what the fuelGR map does (page, blocked or failed parts, page errors and what is on the page), to find why it stays white
- Debug log: newest lines first, so they are not lost when a long log is cut

## 1.5.0
- New tab Fuel: the fuelGR map with the fuel stations and their prices for all of Greece, opened at your location; long-press the map for another place. Refresh reloads it, Back goes back inside the map, and a button opens it in the browser

## 1.4.0
- New tab Strikes (apergia.gr): who strikes today, tomorrow and in the coming weeks, with a filter for public transport
- Push alert (Firebase) for every new public-transport strike and a reminder the evening before; optionally for all strikes (Settings)

## 1.3.0
- Instant alerts through Firebase: a small helper on our server (server/faros_push.py) checks the earthquakes every 30 seconds, the EMY warnings every 5 minutes and the satellite fires every 20 minutes, and the phone shows an alert within seconds. The 15-minute check stays as a backup; nothing is shown twice
- Settings → About shows whether instant alerts are on

## 1.2.0
- Lists appear at once: what was loaded earlier today is shown while the new lists load, the vrisko.gr page opens as soon as the app starts, the pharmacy area is remembered and the lists no longer wait for a fresh location fix
- The map opens close up on your place
- The red number on Alerts counts only what concerns you (warnings for your area, earthquakes you get alerts for, fires near you) and each tab shows its own number

## 1.1.1
- Pharmacies and hospital duties load again: vrisko.gr refused the app's requests (HTTP 403 from its CDN), so they now go through the phone's WebView like a normal browser

## 1.1.0
- The app is now called Φάρος
- Settings → About → Debug log: what the app requested and what came back, with Copy and Share
- Pharmacy area: when the phone cannot name your area, the nearest town is used
- Requests to vrisko.gr now look like the vrisko.gr page itself (it filters unknown clients)

## 1.0.0
- Pharmacies tab: open and on-duty pharmacies nearest first, with today's hours and whether each one is open, on duty or closed right now
- Hospitals tab: Ministry of Health duties (Athens, Thessaloniki, Patra, Argolida, Heraklion, Ioannina, Larisa), clinic filter, and the nearest hospitals and health centres everywhere else
- Phone and Navigation (Google Maps) buttons under every pharmacy and hospital
- Map: pharmacies, hospitals, earthquakes, fires and weather warnings
- Earthquake alerts from the magnitude and distance you choose, with an "I'm OK" button
- Alerts for new fires near you (NASA satellites) and the Civil Protection fire-risk map
- EMY weather warnings for your area: rain and floods, snow and frost, heatwave, strong winds
- SOS: 112, 166, 199, 100, 108 and the Poison Centre with one tap
- "I'm OK" SMS with your location to the people you choose
- Preparedness guide and emergency-kit checklist
- Home Screen widget: nearest open pharmacy and latest earthquake
- Greek and English, light and dark theme, Material You colours
- Updates itself from GitHub Releases
