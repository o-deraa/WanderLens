# WanderLens - Final 10 Core Feature Code Showcase

Dokumen ini berisi 10 potongan kode sumber asli dari repository WanderLens untuk
kebutuhan presentasi dan product pitching. Setiap fitur mendapat tepat satu slide
dan tepat satu screenshot kode.

Referensi sumber:

- Branch: `feat/p10-ui-auth-integration`
- Commit: `adb58a379baa340ae079f465c6629d391fd60d81`
- Working tree tidak diubah oleh tugas ini. Beberapa file sedang dalam keadaan
  modified dari pekerjaan sebelumnya; potongan kode di bawah mengacu pada isi
  file saat dokumen ini dibuat.

---

## Ringkasan

| Slide | Fitur | File | Baris | Jumlah baris | Bahasa |
|-------|-------|------|-------|--------------|--------|
| 01 | Smart Explore | backend/app/services/ai/tools/executor.py | 258-271 | 14 | Python |
| 02 | AI Adventure Planner | backend/app/services/ai/itinerary.py | 560-570 | 11 | Python |
| 03 | Intelligent Routing | app/src/main/java/com/deradoesstuff/wanderlens/core/map/WanderLensMap.kt | 588-604 | 17 | Kotlin |
| 04 | Travel Lens Multimodal | backend/app/services/vision/service.py | 71-82 | 12 | Python |
| 05 | Travel Lens Image Processing | app/src/main/java/com/deradoesstuff/wanderlens/feature/lens/ImageProcessing.kt | 129-136 | 8 | Kotlin |
| 06 | Personal Tour Guide | backend/app/services/ai/guide.py | 255-266 | 12 | Python |
| 07 | Audio Tour Guide | app/src/main/java/com/deradoesstuff/wanderlens/feature/guide/GuideSpeaker.kt | 138-148 | 11 | Kotlin |
| 08 | Adventure Mode Quest Validation | app/src/main/java/com/deradoesstuff/wanderlens/data/repository/RoomQuestRepository.kt | 161-178 | 18 | Kotlin |
| 09 | Gamification System | app/src/main/java/com/deradoesstuff/wanderlens/data/repository/RoomQuestRepository.kt | 277-291 | 15 | Kotlin |
| 10 | Travel Journal | app/src/main/java/com/deradoesstuff/wanderlens/data/local/WanderLensDatabase.kt | 406-407 | 2 | Kotlin |

Catatan penting:

- Slide 03 berisi 17 baris dan slide 08 berisi 18 baris, melebihi panduan 15 baris.
  Bagian yang bisa dipotong ada di bagian "Additional context" masing-masing.
- Slide 10 hanya 2 baris karena inti klaimnya justru satu kolom terpisah. Bila
  slide terasa terlalu kosong, gabungkan dengan baris 394 dan 395 sebagai header.

---

## Slide 01 - Smart Explore

**Source file:**
`backend/app/services/ai/tools/executor.py`

**Class or function:**
`ToolExecutor._resolve_waypoints`

**Screenshot location:**
Baris 258 sampai 271

**Search keyword:**
`first instead of inventing coordinates`

**Code length:**
14 baris

**Actual source code:**

```python
def _resolve_waypoints(self, waypoints: list[Any]) -> list[GeoPoint] | str:
    """Map validated waypoint args to coordinates, or explain the failure."""
    if len(waypoints) > self._max_waypoints:
        return f"At most {self._max_waypoints} waypoints are allowed."
    points: list[GeoPoint] = []
    for index, waypoint in enumerate(waypoints, start=1):
        if waypoint.place_id:
            known = self._known.get(waypoint.place_id)
            if known is None:
                return (
                    f"Waypoint {index} refers to place id '{sanitize_text(waypoint.place_id, 80)}' "
                    "which is not in this conversation's verified results. Search for it "
                    "first instead of inventing coordinates."
                )
            points.append(known.point)
```

**Lines to highlight:**

- `known = self._known.get(waypoint.place_id)`
- `if known is None:` dengan pesan "instead of inventing coordinates"
- `points.append(known.point)`

**Isi PPT:**

- Judul: AI Tidak Boleh Mengarang Koordinat
- Deskripsi: Setiap titik rute harus merujuk place id yang sudah terverifikasi di percakapan ini.
- Highlight:
  - Whitelist id tempat, bukan dispatch bebas.
  - Id tak dikenal ditolak dengan pesan eksplisit.
  - Koordinat selalu berasal dari record provider.
- Teknologi: Python, FastAPI, Geoapify

**Narasi Presentasi:**

"Pada Smart Explore, model bahasa boleh mengusulkan tempat, tetapi tidak boleh
mengarang koordinat. Fungsi ini memetakan setiap waypoint yang diminta model.
Kalau model menyebut place id, sistem hanya menerima id yang benar-benar muncul
di hasil pencarian sebelumnya. Bila id itu tidak dikenal, permintaan ditolak
dengan pesan 'cari dulu, jangan mengarang koordinat'. Jadi AI tetap bisa
berpikir, sementara data geografis tetap berasal dari provider."

**Additional context:**

`self._known` diisi oleh `register_known_places` setiap kali sebuah tool
mengembalikan tempat baru. Cara ini memastikan rantai tool berikutnya hanya
memakai hasil yang sudah nyata.

**Potential lecturer question:**

"Bagaimana kalau model tetap mengirim latitude dan longitude langsung?"

Jawaban: Itu masuk ke cabang `else` pada baris 273 dan diterima sebagai koordinat
polos, karena waypoint tanpa place id memang berasal dari input pengguna. Yang
ditolak adalah id tempat fiktif.

---

## Slide 02 - AI Adventure Planner

**Source file:**
`backend/app/services/ai/itinerary.py`

**Class or function:**
`ItineraryService._fit_to_budget`

**Screenshot location:**
Baris 560 sampai 570

**Search keyword:**
`for count in range(len(stops), 0, -1)`

**Code length:**
11 baris

**Actual source code:**

```python
        for count in range(len(stops), 0, -1):
            total = total_for(count)
            if total is None or total <= available_minutes:
                if count == original:
                    return stops, route, 0
                assumptions.append(
                    f"The trip was limited to {count} stop(s) so it fits in "
                    f"{available_minutes} minutes."
                )
                return stops[:count], route, original - count
        return stops, route, 0
```

**Lines to highlight:**

- `for count in range(len(stops), 0, -1)`
- `if total is None or total <= available_minutes:`
- `return stops[:count], route, original - count`

**Isi PPT:**

- Judul: Rencana yang Benar-Benar Muat
- Deskripsi: Sistem memangkas stop dari akhir sampai total waktu perjalanan sesuai anggaran pengguna.
- Highlight:
  - Iterasi mundur dari jumlah stop terbanyak.
  - Panjang kandidat diuji dengan leg rute yang sudah nyata.
  - Hasilnya selalu prefix, jadi tidak perlu routing ulang.
- Teknologi: Python, FastAPI, Geoapify Routing

**Narasi Presentasi:**

"Setelah rute dihitung, sistem harus memastikan rencananya muat dalam waktu
yang diminta pengguna. Fungsi ini menguji dari jumlah stop terbanyak lalu turun
satu per satu. Untuk setiap panjang kandidat, total menit dihitung dari durasi
leg yang sudah nyata dari provider. Begitu totalnya masuk anggaran, kandidat
itulah yang dipakai, dan jumlah stop yang dibuang dilaporkan sebagai asumsi.
Karena yang diambil selalu potongan awal, data leg tetap valid tanpa perlu
menghitung rute kedua kali."

**Additional context:**

Baris 531 sampai 535 adalah gerbang awal: fungsi langsung kembali bila tidak ada
anggaran waktu, tidak ada rute, atau bila pengguna sendiri yang memilih destinasi.
Jadi destinasi pilihan pengguna tidak pernah dipangkas.

**Potential lecturer question:**

"Mengapa tidak memanggil ulang routing setelah memangkas stop?"

Jawaban: Karena yang diambil adalah prefix dari rantai yang sudah dirutekan,
leg untuk sisa stop tetap valid. Memanggil ulang hanya membuang kuota provider.

---

## Slide 03 - Intelligent Routing

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/core/map/WanderLensMap.kt`

**Class or function:**
`ItineraryOverlay.toRouteFeatureCollection` (ekstensi privat)

**Screenshot location:**
Baris 594 sampai 604

**Search keyword:**
`toRouteFeatureCollection`

**Code length:**
17 baris (termasuk 4 baris komentar di atasnya pada rentang 588 sampai 604)

**Actual source code:**

```kotlin
private fun ItineraryOverlay?.toRouteFeatureCollection(): FeatureCollection {
    if (this == null || segments.isEmpty()) return EMPTY_FEATURES
    val features = segments
        .filter { it.size >= 2 }
        .map { segment ->
            Feature.fromGeometry(
                LineString.fromLngLats(segment.map { Point.fromLngLat(it.longitude, it.latitude) }),
            )
        }
    return FeatureCollection.fromFeatures(features)
}
```

**Lines to highlight:**

- `.filter { it.size >= 2 }`
- `LineString.fromLngLats(...)`
- `FeatureCollection.fromFeatures(features)`

**Isi PPT:**

- Judul: Geometri Rute Nyata di Peta
- Deskripsi: Setiap segmen provider digambar sebagai LineString terpisah, bukan disambung jadi satu garis lurus.
- Highlight:
  - Satu fitur per segmen, bukan satu garis gabungan.
  - Titik minimal dua agar tidak menggambar segmen kosong.
  - MapLibre merender hasilnya sebagai layer GeoJSON.
- Teknologi: Kotlin, MapLibre, GeoJSON

**Narasi Presentasi:**

"Rute yang tampil di peta berasal dari geometri nyata provider, bukan garis
lurus antar titik. Fungsi ini mengubah setiap segmen rute menjadi fitur
LineString sendiri. Segmen sengaja tidak disatukan, karena menyambung dua leg
akan menggambar garis lurus melewati area yang sebenarnya tidak pernah dirutekan
provider. Segmen dengan kurang dari dua titik dibuang. Hasilnya dikirim ke
MapLibre sebagai FeatureCollection dan dirender sebagai layer garis."

**Additional context:**

Aplikasi ini tidak memiliki navigasi turn-by-turn. Yang ditampilkan adalah
geometri rute dan penanda stop bernomor. Bila ingin 15 baris, hapus baris
`if (this == null || segments.isEmpty())` dan komentar dokumentasinya.

**Potential lecturer question:**

"Mengapa tidak digabung menjadi satu polyline agar lebih murah?"

Jawaban: Karena setiap segmen berasal dari leg provider yang berbeda. Menggabung
akan menghasilkan garis lurus di antara leg, yang tidak sesuai kenyataan.

---

## Slide 04 - Travel Lens Multimodal

**Source file:**
`backend/app/services/vision/service.py`

**Class or function:**
`VisionService.analyse`

**Screenshot location:**
Baris 71 sampai 82

**Search keyword:**
`data_base64=base64.b64encode(sanitised)`

**Code length:**
12 baris

**Actual source code:**

```python
        request = MultimodalGenerationRequest(
            prompt=_build_prompt(mode=mode, question=asked, target_language=target_language),
            images=[
                ImageInput(
                    mime_type=mime,  # type: ignore[arg-type]
                    data_base64=base64.b64encode(sanitised).decode("ascii"),
                )
            ],
            # Server-controlled instruction: the client cannot supply one.
            system_instruction=build_vision_instruction(mode),
            temperature=0.2,
        )
```

**Lines to highlight:**

- `data_base64=base64.b64encode(sanitised).decode("ascii")`
- `system_instruction=build_vision_instruction(mode)`
- `prompt=_build_prompt(mode=mode, ...)`

**Isi PPT:**

- Judul: Dari Foto Menjadi Input AI
- Deskripsi: Gambar yang sudah disanitasi dikodekan base64 lalu dikirim bersama instruksi server untuk mode yang dipilih.
- Highlight:
  - Mode menentukan prompt dan instruksi, bukan klien.
  - Gambar dikirim sebagai bagian multimodal, bukan URL.
  - Suhu rendah agar output konsisten.
- Teknologi: Python, FastAPI, Gemini atau Groq Vision

**Narasi Presentasi:**

"Di Travel Lens, foto pengguna benar-benar menjadi input ke model multimodal.
Fungsi ini membangun satu permintaan yang menggabungkan prompt, gambar, dan
instruksi sistem. Gambar yang sudah disanitasi dikodekan base64 dan dikirim
sebagai bagian dari pesan. Yang penting, instruksi sistem ditentukan server
berdasarkan mode analisis, jadi klien tidak bisa menyisipkan perintah sendiri.
Suhu rendah dipakai supaya jawaban lebih konsisten antar percobaan."

**Additional context:**

`validate_upload` sudah membersihkan metadata sebelum baris yang ditampilkan.
`_apply_resolved_mode` memastikan blok landmark, food, atau translation hanya
muncul jika memang diminta.

**Potential lecturer question:**

"Apakah gambar disimpan di server?"

Jawaban: Tidak. Gambar diproses di memori, metadata dihapus, dan tidak ditulis
ke penyimpanan.

---

## Slide 05 - Travel Lens Image Processing

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/feature/lens/ImageProcessing.kt`

**Class or function:**
`ImageProcessing.process`

**Screenshot location:**
Baris 129 sampai 136

**Search keyword:**
`while (bytes.size > MAX_PROCESSED_BYTES`

**Code length:**
8 baris

**Actual source code:**

```kotlin
        try {
            var quality = START_QUALITY
            var bytes = compress(resized, quality)
            while (bytes.size > MAX_PROCESSED_BYTES && quality > MIN_QUALITY) {
                quality -= 10
                bytes = compress(resized, quality)
            }
            if (bytes.size > MAX_PROCESSED_BYTES) return null
```

**Lines to highlight:**

- `var quality = START_QUALITY`
- `while (bytes.size > MAX_PROCESSED_BYTES && quality > MIN_QUALITY)`
- `quality -= 10`

**Isi PPT:**

- Judul: Kompresi Adaptif Sebelum ke AI
- Deskripsi: Kualitas JPEG diturunkan bertahap sampai ukuran file masuk batas, bukan dipotong sekali jadi.
- Highlight:
  - Loop menurunkan kualitas per 10 poin.
  - Berhenti saat batas tercapai atau kualitas minimum.
  - Gagal secara jujur bila batas tetap tidak tercapai.
- Teknologi: Kotlin, Android Bitmap, JPEG

**Narasi Presentasi:**

"Sebelum dikirim ke AI, foto diperkecil dan dikompres di perangkat. Bagian ini
adalah inti kompresi adaptifnya. Kualitas awal dicoba dulu, lalu selama ukuran
byte masih melebihi batas dan kualitas masih di atas minimum, kualitas
diturunkan sepuluh poin dan dikompres ulang. Kalau batas tetap tidak tercapai,
fungsi mengembalikan null alih-alih mengirim file yang terlalu besar. Hasil
kompresi ulang ini juga otomatis membuang EXIF dan koordinat GPS."

**Additional context:**

Orientasi EXIF diterapkan pada baris 115 sampai 121 sebelum kompresi, jadi foto
tidak miring. `compress` memakai `Bitmap.compress` pada buffer baru sehingga
metadata tidak ikut tersalin.

**Potential lecturer question:**

"Mengapa tidak langsung memakai kualitas rendah saja?"

Jawaban: Karena kualitas tetap dipertahankan selama batas ukuran belum
terlampaui. Penurunan hanya dilakukan bila perlu.

---

## Slide 06 - Personal Tour Guide

**Source file:**
`backend/app/services/ai/guide.py`

**Class or function:**
`_context_lines`

**Screenshot location:**
Baris 255 sampai 266

**Search keyword:**
`opening_hours (provider)`

**Code length:**
12 baris

**Actual source code:**

```python
    lines = [f"name: {sanitize_text(destination.name, 200)}"]
    if destination.formatted_address:
        lines.append(f"address: {sanitize_text(destination.formatted_address, 300)}")
    if destination.categories:
        lines.append("categories: " + sanitize_text(", ".join(destination.categories), 200))
    if destination.opening_hours:
        lines.append(f"opening_hours (provider): {sanitize_text(destination.opening_hours, 200)}")
    # The itinerary is context for *this* destination, never a route the guide asserts.
    stops = getattr(itinerary, "stops", None) or []
    if stops:
        total = getattr(itinerary, "total_stops", len(stops))
        lines.append(f"itinerary: this destination is one of {total} stops")
```

**Lines to highlight:**

- `lines = [f"name: {sanitize_text(destination.name, 200)}"]`
- `lines.append(f"opening_hours (provider): ...")`
- `lines.append(f"itinerary: this destination is one of {total} stops")`

**Isi PPT:**

- Judul: Konteks Destinasi untuk Guide
- Deskripsi: Fakta destinasi disusun menjadi baris konteks yang dibatasi dan disanitasi sebelum ke model.
- Highlight:
  - Setiap fakta dibatasi panjangnya.
  - Fakta diberi label "(provider)" agar jelas sumbernya.
  - Itinerary hanya konteks, bukan rute yang diklaim guide.
- Teknologi: Python, FastAPI, Geoapify

**Narasi Presentasi:**

"Guide yang baik butuh konteks, bukan hanya nama tempat. Fungsi ini menyusun
fakta destinasi menjadi beberapa baris teks yang dikirim ke model. Nama,
alamat, kategori, dan jam buka masing-masing dibatasi panjangnya dan
disanitasi, karena teks itu diperlakukan sebagai data, bukan instruksi. Fakta
dari provider diberi label provider supaya tidak tertukar dengan penjelasan
AI. Bila pengguna punya itinerary, itu ditambahkan hanya sebagai konteks."

**Additional context:**

Hasilnya dipakai oleh `generate` pada baris 88 sampai 90 dan oleh `follow_up`
pada baris 158 sehingga pertanyaan lanjutan memakai konteks yang sama.

**Potential lecturer question:**

"Apa bedanya fakta provider dan penjelasan AI di guide?"

Jawaban: Fakta provider hanya nama, alamat, kategori, dan jam buka. Sejarah,
budaya, dan tips adalah penjelasan AI dan selalu disertai `EXPLANATION_LIMITATION`.

---

## Slide 07 - Audio Tour Guide

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/feature/guide/GuideSpeaker.kt`

**Class or function:**
`AndroidGuideSpeaker.speak`

**Screenshot location:**
Baris 138 sampai 148

**Search keyword:**
`TextToSpeech.QUEUE_ADD, null, "guide-`

**Code length:**
11 baris

**Actual source code:**

```kotlin
            requestFocus()
            section = sectionIndex
            this.onFinished = onFinished
            this.onError = onError
            pendingChunks = chunks.size
            // QUEUE_ADD with the whole section: chunk boundaries are internal, so the caller
            // sees one section start and one section end rather than several.
            engine.setOnUtteranceProgressListener(listener)
            chunks.forEachIndexed { i, chunk ->
                engine.speak(chunk, TextToSpeech.QUEUE_ADD, null, "guide-$sectionIndex-$i")
            }
```

**Lines to highlight:**

- `pendingChunks = chunks.size`
- `engine.speak(chunk, TextToSpeech.QUEUE_ADD, null, ...)`
- `engine.setOnUtteranceProgressListener(listener)`

**Isi PPT:**

- Judul: Narasi Guide Dibacakan di Perangkat
- Deskripsi: Teks guide dipecah menjadi potongan lalu dibacakan dengan TextToSpeech Android secara berurutan.
- Highlight:
  - QUEUE_ADD menjaga urutan potongan.
  - Satu section menghasilkan satu callback selesai.
  - Suara diproses lokal, bukan cloud.
- Teknologi: Kotlin, Android TextToSpeech

**Narasi Presentasi:**

"Guide yang sudah dibuat diubah menjadi suara langsung di perangkat. Teks satu
section dipecah menjadi beberapa potongan kalimat. Semua potongan dimasukkan ke
antrean TextToSpeech dengan QUEUE_ADD supaya urutannya terjaga, dan jumlah
potongan dicatat agar pemanggil hanya menerima satu callback selesai per
section. Yang penting, narasi ini diproses lokal oleh mesin TTS Android, jadi
mendengarkan ulang tidak memanggil AI lagi dan tidak memakai kuota."

**Additional context:**

`NarrationPlaylist` menyimpan indeks section aktif sehingga jeda dan lanjut
kembali pada section yang sama tidak membuat permintaan AI baru.

**Potential lecturer question:**

"Apakah narasi memakai internet?"

Jawaban: Tidak untuk pembuatan suara. Sebagian mesin TTS Android mengunduh voice
data sekali, tetapi teks guide tidak dikirim ke layanan AI lagi.

---

## Slide 08 - Adventure Mode Quest Validation

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/data/repository/RoomQuestRepository.kt`

**Class or function:**
`RoomQuestRepository.completeGpsObjective`

**Screenshot location:**
Baris 161 sampai 178

**Search keyword:**
`Location fix is stale`

**Code length:**
18 baris

**Actual source code:**

```kotlin
        val ageSeconds = (clock() - userLocation.timestampMillis) / 1000L
        if (ageSeconds > MAX_GPS_AGE_SECONDS) {
            return Result.failure(
                IllegalArgumentException(
                    "Location fix is stale (${ageSeconds}s old). " +
                        "Required: within $MAX_GPS_AGE_SECONDS s.",
                ),
            )
        }
        val distance = userLocation.point.distanceMetersTo(target)
        if (distance > MAX_GPS_RADIUS_METERS) {
            val name = objective.targetPlaceName ?: quest.providerDestination?.name ?: "target location"
            return Result.failure(
                IllegalArgumentException(
                    "You are ${distance.toInt()}m away from $name. " +
                        "Must be within ${MAX_GPS_RADIUS_METERS.toInt()}m to check in.",
                ),
            )
```

**Lines to highlight:**

- `val ageSeconds = (clock() - userLocation.timestampMillis) / 1000L`
- `val distance = userLocation.point.distanceMetersTo(target)`
- `if (distance > MAX_GPS_RADIUS_METERS)`

**Isi PPT:**

- Judul: Check-in GPS Berlapis
- Deskripsi: Check-in lolos hanya bila fix masih segar dan jarak Haversine ke target dalam radius.
- Highlight:
  - Kesegaran fix maksimal 60 detik.
  - Jarak dihitung dengan formula Haversine.
  - Radius maksimal 100 meter dari titik provider.
- Teknologi: Kotlin, Room, Android Location, Haversine

**Narasi Presentasi:**

"Adventure Mode memvalidasi kehadiran fisik dengan dua lapis pemeriksaan.
Pertama, umur fix GPS dihitung dari selisih waktu sekarang dengan timestamp
lokasi. Kalau lebih dari enam puluh detik, check-in ditolak karena posisinya
dianggap basi. Kedua, jarak ke target dihitung memakai formula Haversine, dan
harus dalam radius seratus meter dari koordinat yang diberikan provider.
Sebelum kedua pemeriksaan ini, akurasi GPS juga dibatasi lima puluh meter."

**Additional context:**

Delapan belas baris melebihi batas 15. Untuk slide, potong blok pesan error dan
sisakan baris 161 sampai 163 serta 170 sampai 171. Validasi ini bukan sistem
anti-cheat sempurna: aplikasi mock location masih bisa memalsukan fix.

**Potential lecturer question:**

"Apakah validasi ini bisa ditembus?"

Jawaban: Bisa. Ini validasi jarak, akurasi, dan kesegaran, bukan bukti
kriptografis kehadiran. Aplikasi mock location masih dapat memalsukan koordinat.

---

## Slide 09 - Gamification System

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/data/repository/RoomQuestRepository.kt`

**Class or function:**
`RoomQuestRepository.completeObjective`

**Screenshot location:**
Baris 277 sampai 291

**Search keyword:**
`its primary key makes a second award impossible`

**Code length:**
15 baris

**Actual source code:**

```kotlin
        // The completion row is the reward: its primary key makes a second award impossible.
        val quest = row.toDomain()
        val awarded = dao.insertCompletion(
            QuestCompletionEntity(
                quest_id = questId,
                category = quest.category.name,
                difficulty = quest.difficulty.name,
                xp = quest.xpReward,
                completed_at = now,
            ),
        ) != -1L

        if (awarded) {
            unlockAchievements(now)
        }
```

**Lines to highlight:**

- `val awarded = dao.insertCompletion(`
- `) != -1L`
- `if (awarded) { unlockAchievements(now) }`

**Isi PPT:**

- Judul: XP Diberikan Sekali, Secara Atomik
- Deskripsi: Baris completion memakai primary key sehingga insert kedua otomatis gagal dan XP tidak bertambah lagi.
- Highlight:
  - Seluruh alur berjalan dalam satu transaksi Room.
  - `INSERT OR IGNORE` mengembalikan -1 untuk duplikat.
  - Achievement hanya dihitung bila hadiah benar-benar diberikan.
- Teknologi: Kotlin, Room, SQLite Transaction

**Narasi Presentasi:**

"Hadiah XP tidak boleh dobel, bahkan kalau dua proses berjalan bersamaan.
Fungsi ini menulis satu baris completion di dalam transaksi database. Kuncinya
ada di primary key tabel completion, yaitu quest id. Karena insert memakai
mode ignore, percobaan kedua untuk quest yang sama tidak menambah baris dan
mengembalikan minus satu. Dari nilai itulah variabel awarded ditentukan, dan
achievement hanya dihitung kalau hadiah benar-benar baru diberikan."

**Additional context:**

`completeObjective` dipanggil dari transaksi `db.withTransaction`, sehingga
penulisan status, baris completion, dan achievement semuanya berhasil atau
semuanya batal.

**Potential lecturer question:**

"Mengapa tidak memakai pengecekan `if (xpAwarded)` di level aplikasi?"

Jawaban: Karena dua permintaan bisa lolos pengecekan bersamaan. Yang menjamin
adalah primary key di database, bukan kondisi di memori.

---

## Slide 10 - Travel Journal

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/data/local/WanderLensDatabase.kt`

**Class or function:**
`JournalEntryEntity`

**Screenshot location:**
Baris 406 sampai 407

**Search keyword:**
`AI-written text, kept separate`

**Code length:**
2 baris

**Actual source code:**

```kotlin
    /** AI-written text, kept separate so it can never overwrite what the user wrote. */
    val ai_summary: String? = null,
```

**Lines to highlight:**

- `val ai_summary: String? = null`

**Isi PPT:**

- Judul: Ringkasan AI Tidak Menimpa Tulisan Pengguna
- Deskripsi: Ringkasan buatan AI disimpan di kolom terpisah, sehingga teks asli pengguna tidak pernah berubah.
- Highlight:
  - Kolom terpisah, bukan menimpa `body`.
  - Nullable, jadi entri tanpa ringkasan tetap valid.
  - Penulisan ringkasan memakai query update khusus.
- Teknologi: Kotlin, Room, SQLite

**Narasi Presentasi:**

"Di Travel Journal, AI hanya menambahkan, tidak pernah mengganti. Karena itu
ringkasan buatan AI disimpan pada kolom sendiri, ai_summary, terpisah dari
kolom body yang berisi tulisan pengguna. Kolom ini nullable, jadi entri tanpa
ringkasan tetap valid. Penulisan ringkasan juga memakai query update yang hanya
menyentuh kolom ai_summary, sehingga teks asli pengguna tidak mungkin tertimpa
oleh proses apa pun."

**Additional context:**

Query yang disebut ada di baris 427 dan 428:
`UPDATE journal_entries SET ai_summary = :summary, updated_at = :now WHERE entry_id = :id`.
Bila slide terasa kosong, sertakan baris 394 dan 395 sebagai header entity,
sehingga totalnya empat baris.

**Potential lecturer question:**

"Kalau pengguna mengedit entri setelah ringkasan dibuat, apakah ringkasan lama
tetap ada?"

Jawaban: Ya, sampai ringkasan dihasilkan ulang. `insert` memakai REPLACE untuk
entri, sedangkan ringkasan hanya berubah lewat `setAiSummary`.

---

## Pemeriksaan Kualitas

- Jumlah fitur: 10.
- Jumlah potongan kode: 10, satu per fitur.
- Batas 15 baris: slide 03 (17 baris termasuk komentar) dan slide 08 (18 baris)
  melebihi batas. Cara memotongnya dijelaskan pada masing-masing "Additional
  context".
- Semua path file lengkap dan relatif terhadap root repository.
- Semua rentang baris sudah diverifikasi terhadap isi file saat ini.
- Semua potongan berasal dari implementasi aktif. `RoomQuestRepository` adalah
  implementasi yang dipakai di `WanderLensApp.kt` baris 408, bukan
  `InMemoryQuestRepository`.
- Tidak ada kredensial, token, atau API key di seluruh dokumen.
- Klaim yang dihindari: navigasi turn-by-turn, GPS anti-cheat sempurna,
  identifikasi visual definitif dari AI, dan penimpaan konten pengguna oleh AI.
