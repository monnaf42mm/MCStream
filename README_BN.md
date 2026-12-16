# MCStream (Android)

MCStream হলো Kotlin + Jetpack Compose ভিত্তিক Android media catalog ও player app।

## বর্তমান বৈশিষ্ট্য
- TVMaze দিয়ে series search, popular series এবং episode list
- ঐচ্ছিক TMDB API key দিয়ে movie search
- Media3 ExoPlayer দিয়ে অনুমোদিত direct HTTPS media playback
- SRT/VTT subtitle URL support
- Watchlist ও watch history
- Android Download Manager দিয়ে অনুমোদিত direct HTTPS download
- আলাদা Stremio Add-on Manager: HTTPS manifest যাচাই এবং stream resource lookup
- আলাদা CloudStream Repository Manager: repo.json-এর pluginLists থেকে plugins.json লোড, সরাসরি plugins.json Array parse, Plugin নাম/সংস্করণ/ধরন/বর্ণনা/ভাষা/প্যাকেজ সাইজ/API version দেখানো, repository সংরক্ষণ ও মুছে ফেলা
- Phisher98 repository-এর জন্য URL preset; Add Repository চাপার আগে URL বসিয়ে দেয়

## গুরুত্বপূর্ণ সীমাবদ্ধতা
CloudStream Manager বর্তমানে repository ও plugin metadata reader মাত্র; এটি repo.json এবং plugins.json (JSON Array) পড়তে পারে। CloudStream-এর Kotlin/Java plugin runtime, sandbox, plugin installation/execution এবং পূর্ণ compatibility layer এই build-এ নেই। Stremio support-ও পূর্ণ Stremio compatibility নয়; এটি manifest-এর stream resource এবং direct HTTPS URL-এর সীমিত support। DRM bypass, torrent/debrid বা অননুমোদিত content source সমর্থিত নয়।

## Build
GitHub Actions workflow `Build MCStream APK` push বা manual `workflow_dispatch`-এ debug APK তৈরি করে। Java 17 ও Gradle 8.9 ব্যবহার করা হয়।
