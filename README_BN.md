# MCStream Android — Stage 2

Kotlin + Jetpack Compose ভিত্তিক Android অ্যাপ। Java/Kotlin target 17।

## এই সংস্করণে যুক্ত
- TVMaze public API: জনপ্রিয় সিরিজ, সিরিজ সার্চ এবং episode তালিকা।
- TMDB Movie Search: Settings-এ নিজের TMDB API key দিলে movie search চালু হবে। TMDB key ছাড়া movie search খালি থাকবে।
- Media3 ExoPlayer: HTTPS direct media URL দিয়ে MP4/HLS/DASH playback (সোর্স/কোডেক সমর্থন সাপেক্ষে)।
- Subtitle URL: SRT/WebVTT track যোগ করার ব্যবস্থা।
- Android DownloadManager: অনুমোদিত HTTPS direct media URL ডাউনলোড কিউতে পাঠায়।
- Watchlist এবং History: ডিভাইসে SharedPreferences-এ সংরক্ষণ।
- Stremio Add-on: HTTPS `manifest.json` পড়া, addon নাম/ID/catalog metadata শনাক্ত এবং local list-এ সংরক্ষণ।
- GitHub Actions workflow দিয়ে debug APK build।

## গুরুত্বপূর্ণ সীমাবদ্ধতা
- TVMaze মূলত TV/series metadata API; এটি video stream দেয় না। TMDB-ও metadata service, stream provider নয়।
- প্লে করার জন্য ব্যবহারকারীকে অনুমোদিত provider থেকে পাওয়া direct HTTPS media URL দিতে হবে। কোনো piracy scraper, DRM bypass বা বেআইনি stream source অন্তর্ভুক্ত নয়।
- Stremio compatibility এখন manifest discovery/registration পর্যায়ে। পূর্ণ catalog, metadata এবং stream resource adapter পরবর্তী কাজ।
- CloudStream ও Nuvio extension runtime আলাদা; এই প্রকল্পে তাদের arbitrary plugin code চালানো হয় না। প্রতিটি ecosystem-এর নির্দিষ্ট API/SDK ও নিরাপদ adapter দরকার। তাই “পূর্ণ compatibility” দাবি করা হচ্ছে না।
- DownloadManager শুধু সরাসরি ডাউনলোডযোগ্য URL-এ কাজ করে; DRM/segmented protected stream ডাউনলোড করে না।
- API call ও APK build এই পরিবেশে end-to-end device test করা হয়নি। GitHub Actions-এ build চালিয়ে পরীক্ষা করতে হবে।

## Build APK (Android ফোন থেকেও)
1. ZIP extract করো। Root-এ `app`, `.github`, `build.gradle.kts`, `settings.gradle.kts` থাকতে হবে।
2. GitHub repository-তে Extract করা ফাইলগুলো upload/commit করো; ZIP-কে সরাসরি project root হিসেবে upload কোরো না।
3. Actions → `Build MCStream APK` → Run workflow।
4. সফল run-এর Artifacts থেকে `MCStream-debug-apk` ডাউনলোড করো।

## API
- TVMaze: `https://api.tvmaze.com` — public show/episode metadata.
- TMDB: `https://api.themoviedb.org/3` — optional user-supplied API key required.
