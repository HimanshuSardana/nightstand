# nightstand for phones

The shelf and the reader as a React Native app (Expo, expo-router), talking to
the Go api in `../backend`.

```bash
npm install
EXPO_PUBLIC_API_URL=http://192.168.1.10:8000 npm start
```

The shelf is native. The reader is the web app's page inside a web view: pdf.js
and epub.js need a browser engine, so reimplementing them natively is a separate
project. `EXPO_PUBLIC_READER_URL` points at the Next app (default: the api's
host on port 3000).

Without a variable the app uses `http://10.0.2.2:8000` on Android (the emulator's
view of your machine) and `http://localhost:8000` elsewhere. A physical phone
needs your machine's LAN address for both.
