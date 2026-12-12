# WanderLens - Code Showcase untuk Presentasi & Product Pitching

Dokumen ini berisi kutipan kode nyata dari repository WanderLens, dipilih untuk
menunjukkan nilai produk dan kompleksitas teknis pada presentasi akhir.

Semua potongan kode diambil dari repository saat ini. Nomor baris mengacu pada
kondisi repository pada saat dokumen ini dibuat. Tidak ada kredensial, token,
atau nilai konfigurasi sensitif yang disertakan.

---

## 1. Ringkasan Showcase

Enam potongan kode terpilih mewakili enam pilar produk:

| No | Fitur | Sisi | Prioritas |
|----|-------|------|-----------|
| 1 | Itinerary: feasibility trimming | Backend | High |
| 2 | Travel Lens: image pipeline | Android | High |
| 3 | Provider router: capability + fallback | Backend | High |
| 4 | Quest GPS check-in + XP atomik | Android | High |
| 5 | Smart Explore: AI tool calling + grounding | Backend | Medium |
| 6 | Heading math: circular smoothing | Android | Medium |

---

## 2. Potongan Kode Terpilih

### 2.1 Itinerary Feasibility Trimming

**Presentation priority:** High

**Source file:**
`backend/app/services/ai/itinerary.py`

**Function or class:**
`ItineraryService.generate`

**Line numbers:** 250-287

**Actual source code:**

```python
        # 4. One bounded feasibility adjustment: drop stops the user did not pin until the
        #    day fits. Trimmed stops are a prefix of the already routed chain, so their legs
        #    are real provider data and no second routing call is needed.
        stops_input, route, dropped = self._fit_to_budget(
            stops_input, route, plan, available_minutes, request, assumptions
        )
        needs_route = (len(stops_input) >= 1 and request.origin is not None) or len(
            stops_input
        ) >= 2

        # 5. Deterministic schedule.
        stops, totals, conflicts = self._schedule(
            request, stops_input, plan, route, mode, available_minutes
        )

        # 6. Honest status and grounding.
        status: Literal["ok", "partial", "unroutable"] = "ok"
        if totals.unroutable_legs or (route is None and needs_route):
            status = "partial"
        if route is None and needs_route:
            status = "unroutable"

        grounding: str = "verified"
        if any(s.origin == "claimed" for s in stops_input):
            grounding = "partial"
        if not area_verified:
            # Places discovered around a default region are real, but the basis for
            # choosing them is not the user's position.
            grounding = "partial"
        if route is None and needs_route:
            grounding = "unverified"
```

**What the code does:**
Fungsi ini adalah inti dari Adventure Planner. Setelah kandidat tempat
ditemukan dan rute dihitung, fungsi melakukan satu penyesuaian kelayakan:
membuang stop yang tidak dipilih sendiri oleh pengguna sampai trip muat dalam
anggaran waktu. Setelah itu jadwal dihitung secara deterministik, lalu status
dan tingkat "grounding" ditetapkan secara jujur berdasarkan data nyata yang
tersedia, bukan asumsi.

**Why this code matters:**
Ini adalah bukti bahwa WanderLens tidak sekadar memanggil model bahasa. Ada
logika bisnis yang memastikan rencana perjalanan benar-benar bisa dijalankan,
dan aplikasi berani menyatakan "partial" atau "unroutable" ketika data provider
tidak mencukupi. Inilah pembeda dari aplikasi travel biasa yang menampilkan
rencana tanpa jaminan.

**Slide content:**
- Judul: Rencana Perjalanan yang Benar-Benar Layak
- Satu kalimat: AI membuat rencana, tetapi logika deterministik memastikan rencana itu muat dalam waktu perjalanan Anda.
- Tiga highlight:
  - Trimming satu arah tanpa routing call kedua.
  - Status jujur: ok, partial, unroutable.
  - Grounding diverifikasi dari data provider, bukan asumsi.

**Presentation narration:**
"Setelah AI mengusulkan destinasi, sistem tidak langsung menampilkannya.
Fungsi ini melakukan satu penyesuaian kelayakan: stop yang tidak Anda pilih
secara eksplisit akan dibuang sampai total waktu perjalanan dan kunjungan muat
dalam anggaran waktu Anda. Yang penting, pemotongan ini memakai data leg rute
yang sudah dihitung sebelumnya, jadi tidak ada panggilan routing kedua. Lalu
sistem menghitung jadwal secara deterministik dan menetapkan status: ok,
partial, atau unroutable. Jadi aplikasi ini berani bilang 'rencana ini belum
tentu muat' daripada menampilkan rencana palsu."

**Visual recommendation:**
Screenshot layar Planner yang menampilkan itinerary dengan timeline stop,
estimasi waktu tiap leg, dan badge status/grounding di bagian atas.

---

### 2.2 Travel Lens Image Pipeline

**Presentation priority:** High

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/feature/lens/ImageProcessing.kt`

**Function or class:**
`ImageProcessing.process`

**Line numbers:** 103-152

**Actual source code:**

```kotlin
        val decoded = BitmapFactory.decodeFile(source.absolutePath, decodeOptions) ?: return null

        // Orientation is read from the source before the bitmap is re-encoded.
        val orientation = runCatching {
            ExifInterface(source.absolutePath)
                .getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val oriented = applyOrientation(decoded, orientation)
        val (targetW, targetH) = targetSize(oriented.width, oriented.height)
        val resized = if (oriented.width != targetW || oriented.height != targetH) {
            oriented.scale(targetW, targetH, filter = true)
        } else {
            oriented
        }

        try {
            var quality = START_QUALITY
            var bytes = compress(resized, quality)
            while (bytes.size > MAX_PROCESSED_BYTES && quality > MIN_QUALITY) {
                quality -= 10
                bytes = compress(resized, quality)
            }
            if (bytes.size > MAX_PROCESSED_BYTES) return null
            destination.outputStream().use { it.write(bytes) }
            return destination
```

**What the code does:**
Pipeline pemrosesan gambar sebelum dikirim ke AI. Gambar dibaca dengan
`inSampleSize` agar hemat memori, orientasi EXIF dibaca dan diterapkan supaya
foto tidak miring, lalu gambar diperkecil ke ukuran target. Kompresi JPEG
dilakukan berulang dengan kualitas menurun sampai ukuran byte di bawah batas.
Karena hasil kompresi ulang tidak membawa EXIF, GPS, atau ICC profile, metadata
pribadi otomatis hilang.

**Why this code matters:**
Ini adalah kontrol teknis yang sering diabaikan aplikasi lain. WanderLens
menjaga privasi (metadata dibuang), menjaga kualitas (orientasi benar), dan
menjaga biaya (ukuran file dibatasi) sebelum gambar menyentuh model AI.
Ini adalah bagian Android-native yang tidak bisa digantikan backend.

**Slide content:**
- Judul: Foto Aman dan Ringan Sebelum ke AI
- Satu kalimat: Setiap foto dioptimasi, diorientasi, dan dibersihkan metadatanya di perangkat sebelum dikirim.
- Tiga highlight:
  - Downsampling hemat memori dengan inSampleSize.
  - Orientasi EXIF diterapkan, bukan diabaikan.
  - Re-encode membuang EXIF, GPS, dan ICC.

**Presentation narration:**
"Ketika pengguna mengambil foto, gambar tidak langsung diunggah. Di perangkat,
gambar ini dibaca dengan sampling yang hemat memori, orientasi EXIF-nya
diterapkan supaya tidak miring, lalu diperkecil ke ukuran target. Kompresi
JPEG kemudian diturunkan kualitasnya bertahap sampai ukuran file di bawah
batas. Efek sampingnya bagus: karena gambar dikompres ulang, EXIF, koordinat
GPS, dan profil ICC ikut terbuang. Jadi privasi pengguna terlindungi dan biaya
analisis AI tetap terkendali."

**Visual recommendation:**
Demo singkat: ambil foto, tunjukkan ukuran file sebelum dan sesudah diproses,
serta foto yang tetap tegak walau diambil miring.

---

### 2.3 Provider Router: Capability dan Fallback

**Presentation priority:** High

**Source file:**
`backend/app/services/ai/router.py`

**Function or class:**
`ProviderRouter._candidate_chain`

**Line numbers:** 328-350

**Actual source code:**

```python
    def _candidate_chain(self, capability: Capability) -> list[tuple[str, Any]]:
        chain: list[tuple[str, Any]] = []
        if (
            self._primary is not None
            and bool(getattr(self._primary, "available", True))
            and supports(self._primary_name, capability)
        ):
            chain.append((self._primary_name, self._primary))
        if (
            self.fallback_enabled
            and self._fallback is not None
            and bool(getattr(self._fallback, "available", True))
            and supports(self._fallback_name, capability)
        ):
            chain.append((self._fallback_name, self._fallback))
        if not chain:
            raise ApiError(
                503,
                ErrorCode.AI_PROVIDERS_UNAVAILABLE,
                f"No configured provider supports the '{capability.value}' capability.",
            )
        return chain
```

**What the code does:**
Fungsi ini menentukan urutan provider yang layak untuk satu jenis permintaan.
Routing tidak berdasarkan nama provider, tetapi berdasarkan kapabilitas:
provider hanya dimasukkan ke rantai jika ia mendeklarasikan kemampuan yang
dibutuhkan (text, structured, tool calling, atau vision). Jika tidak ada
provider yang cocok, sistem mengembalikan error yang jelas, bukan mencoba
provider yang salah.

**Why this code matters:**
Ini adalah alasan WanderLens tetap andal ketika satu provider bermasalah atau
tidak mendukung fitur tertentu. Dengan routing sadar-kapabilitas, model vision
tidak pernah menerima permintaan teks-saja dan sebaliknya, dan fallback hanya
dipakai untuk provider yang benar-benar mampu.

**Slide content:**
- Judul: Routing AI Sadar-Kapabilitas
- Satu kalimat: Permintaan hanya dikirim ke provider yang benar-benar mendukung kemampuannya.
- Tiga highlight:
  - Empat kapabilitas: text, structured, tool calling, vision.
  - Rantai kandidat primer lalu fallback.
  - Gagal cepat dengan pesan jelas, bukan salah provider.

**Presentation narration:**
"Satu hal yang membuat sistem AI kami stabil adalah routing berbasis
kapabilitas. Alih-alih menamai provider, kami mendeklarasikan kemampuan tiap
provider: teks, structured output, tool calling, dan vision. Fungsi ini
membangun rantai kandidat hanya dari provider yang mendukung kemampuan yang
diminta, primer dulu lalu fallback. Kalau tidak ada yang cocok, sistem
mengembalikan error yang jelas. Artinya model vision tidak akan pernah menerima
permintaan teks saja, dan fallback tidak akan dipakai untuk kemampuan yang tidak
ia miliki."

**Visual recommendation:**
Diagram sederhana: kotak permintaan, panah ke rantai provider primer dan
fallback, dengan label kapabilitas di tiap provider. Bisa ditampilkan berdampingan
dengan screenshot halaman status AI.

---

### 2.4 Quest GPS Check-in dan XP Atomik

**Presentation priority:** High

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/data/repository/InMemoryQuestRepository.kt`
dan `app/src/main/java/com/deradoesstuff/wanderlens/data/repository/RoomQuestRepository.kt`

**Function or class:**
`InMemoryQuestRepository.completeGpsObjective` (validasi lapangan) dan
`RoomQuestRepository.completeObjective` (hadiah atomik)

**Line numbers:**
`InMemoryQuestRepository.kt`: 114-150
`RoomQuestRepository.kt`: 242-288

**Actual source code (validasi GPS):**

```kotlin
        // Accuracy check: max 50m
        if (userLocation.accuracyMeters > MAX_GPS_ACCURACY_METERS) {
            return Result.failure(
                IllegalArgumentException("Location accuracy (±${userLocation.accuracyMeters.toInt()}m) is insufficient. Required: ±${MAX_GPS_ACCURACY_METERS.toInt()}m or better."),
            )
        }

        // Age check: max 60s
        val ageSeconds = (System.currentTimeMillis() - userLocation.timestampMillis) / 1000L
        if (ageSeconds > MAX_GPS_AGE_SECONDS) {
            return Result.failure(
                IllegalArgumentException("Location fix is stale (${ageSeconds}s old). Required: within ${MAX_GPS_AGE_SECONDS}s."),
            )
        }

        // Distance check: max 100m
        val distanceMeters = userLocation.point.distanceMetersTo(targetPoint)
        if (distanceMeters > MAX_GPS_RADIUS_METERS) {
```

**Actual source code (hadiah atomik):**

```kotlin
        dao.setStatus(questId, QuestStatus.COMPLETED.name, now)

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

**What the code does:**
Check-in GPS tidak hanya mengecek jarak. Sistem memvalidasi akurasi
maksimal 50 meter, kesegaran fix maksimal 60 detik, lalu jarak Haversine
maksimal 100 meter ke koordinat target dari provider. Setelah objective
terakhir selesai, hadiah XP diberikan di dalam transaksi database. Baris
`quest_completions` memakai primary key pada `quest_id`, sehingga insert kedua
untuk quest yang sama otomatis gagal dan tidak ada XP ganda.

**Why this code matters:**
Ini adalah bukti gamifikasi yang jujur dan aman. Lokasi palsu ditolak karena
akurasi dan kesegaran fix diperiksa, dan integritas hadiah dijaga oleh database,
bukan oleh logika aplikasi yang bisa balapan. Ini adalah teknik mobile yang
nyata: sensor, geometri bola bumi, dan transaksi persisten.

**Slide content:**
- Judul: Check-in Dunia Nyata yang Tidak Bisa Curang
- Satu kalimat: Validasi GPS berlapis dan hadiah XP atomik membuat progres eksplorasi nyata dan tidak bisa diduplikasi.
- Tiga highlight:
  - Akurasi 50 m dan fix segar 60 detik.
  - Jarak Haversine maksimal 100 m.
  - Primary key mencegah XP ganda.

**Presentation narration:**
"Adventure Mode mengubah eksplorasi nyata menjadi tantangan. Saat pengguna
check-in, sistem memeriksa tiga hal: akurasi GPS minimal 50 meter, fix yang
umurnya tidak lebih dari 60 detik, dan jarak Haversine maksimal 100 meter ke
koordinat dari provider. Setelah itu, di sisi database, hadiah XP diberikan di
dalam satu transaksi. Kuncinya ada di primary key tabel completions: kalau quest
yang sama dicoba diselesaikan dua kali, insert kedua otomatis gagal. Jadi XP
tidak bisa digandakan, bahkan saat dua proses berjalan bersamaan."

**Visual recommendation:**
Rekaman layar Quest: membuka quest, menekan check-in, muncul validasi jarak,
lalu animasi XP bertambah dan achievement terbuka.

---

### 2.5 Smart Explore: AI Tool Calling dan Grounding

**Presentation priority:** Medium

**Source file:**
`backend/app/services/ai/orchestrator.py` dan
`backend/app/services/ai/tools/executor.py`

**Function or class:**
`GroundedOrchestrator.run` (loop tool) dan `ToolExecutor._resolve_waypoints`
(batas halusinasi)

**Line numbers:**
`orchestrator.py`: 134-175
`executor.py`: 258-278

**Actual source code (loop tool):**

```python
        for iteration in range(self._max_iterations):
            turn = await self._ai.tool_turn(
                ToolTurnRequest(
                    prompt=request.prompt,
                    system_instruction=instruction,
                    history=context.history,
                    exchanges=exchanges,
                    temperature=request.temperature,
                )
            )
            usage_total = _merge_usage(usage_total, turn.usage)
            finish_reason = turn.finish_reason or finish_reason

            if not turn.tool_calls:
                answer = turn.text
                break

            if executor.calls_remaining == 0:
                limitations.append(
                    f"The {self._max_tool_calls}-call tool limit for one request was reached."
                )
                answer = turn.text
                break

            outcomes = await executor.execute_many(turn.tool_calls)
```

**Actual source code (batas halusinasi):**

```python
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

**What the code does:**
Smart Explore memakai pola agentic loop: model boleh memanggil tool seperti
`find_nearby_places`, `search_places`, dan `calculate_route`, hasilnya
dikembalikan ke model, dan jumlah putaran dibatasi. Batas keras mencegah loop
tak berujung. Saat model meminta rute ke sebuah `place_id`, executor hanya
menerima id yang benar-benar pernah muncul di hasil pencarian. Id yang tidak
dikenal ditolak dengan pesan eksplisit, sehingga model tidak bisa mengarang
koordinat.

**Why this code matters:**
Ini menjawab pertanyaan penting: bagaimana mencegah AI mengarang tempat atau
koordinat. WanderLens tidak mempercayai angka dari model. Semua koordinat
berasal dari record provider, dan model hanya boleh merujuk id yang sudah
terverifikasi. Ini adalah penggabungan AI reasoning dengan data geografis nyata.

**Slide content:**
- Judul: AI yang Tidak Boleh Mengarang Tempat
- Satu kalimat: Model boleh memanggil tool geospasial, tetapi koordinat hanya boleh berasal dari provider.
- Tiga highlight:
  - Agentic loop dengan batas putaran dan batas tool.
  - Allowlist tool, bukan dispatch bebas.
  - Id tempat tak dikenal ditolak, bukan ditebak.

**Presentation narration:**
"Di Smart Explore, kami memakai pola agentic: model bisa memanggil tool
geospasial seperti mencari tempat sekitar atau menghitung rute, lalu hasilnya
dikembalikan ke model. Supaya aman, jumlah putaran dan jumlah tool dibatasi
keras. Yang paling penting: ketika model meminta rute ke sebuah place id,
executor hanya menerima id yang benar-benar muncul di hasil pencarian
sebelumnya. Kalau id itu tidak dikenal, permintaan ditolak dengan pesan
'cari dulu, jangan mengarang koordinat'. Jadi AI berpikir, tetapi data
geografis tetap berasal dari provider, bukan imajinasi model."

**Visual recommendation:**
Screenshot Smart Explore: ketik permintaan seperti 'cari kopi dekat sini',
tunjukkan hasil kartu tempat dengan atribusi provider dan peta.

---

### 2.6 Heading Math dan Circular Smoothing

**Presentation priority:** Medium

**Source file:**
`app/src/main/java/com/deradoesstuff/wanderlens/core/sensor/HeadingMath.kt`

**Function or class:**
`HeadingMath.shortestDeltaDegrees` dan `CircularHeadingSmoother.update`

**Line numbers:** 30-38 dan 84-95

**Actual source code:**

```kotlin
    fun shortestDeltaDegrees(from: Float, to: Float): Float {
        val delta = normalizeDegrees(to) - normalizeDegrees(from)
        return when {
            delta > HALF_CIRCLE_DEGREES -> delta - FULL_CIRCLE_DEGREES
            delta < -HALF_CIRCLE_DEGREES -> delta + FULL_CIRCLE_DEGREES
            else -> delta
        }
    }
```

```kotlin
    fun update(rawDegrees: Float): Float {
        val normalized = HeadingMath.normalizeDegrees(rawDegrees)
        val previous = smoothed
        if (previous == null) {
            smoothed = normalized
            return normalized
        }
        val delta = HeadingMath.shortestDeltaDegrees(previous, normalized)
        val next = HeadingMath.normalizeDegrees(previous + delta * smoothingFactor)
        smoothed = next
        return next
    }
```

**What the code does:**
Kompas digital bergerak pada lingkaran, sehingga rata-rata dan interpolasi
linear biasa salah. Contohnya, 350 derajat dan 10 derajat seharusnya bergerak
20 derajat melewati utara, bukan 340 derajat lewat selatan. Fungsi ini
menghitung delta terpendek pada lingkaran, lalu memakainya untuk low-pass
filter yang stabil. Hasilnya jarum kompas dan cone arah di peta bergerak halus
tanpa melompat saat melewati utara.

**Why this code matters:**
Ini adalah detail mobile yang sering diabaikan. Sensor rotasi Android
menghasilkan heading yang berisik, dan tanpa matematika sudut yang benar,
indikator arah akan berputar liar setiap kali melewati utara. Kode ini murni
dan bisa diuji tanpa perangkat, yang membuatnya andal.

**Slide content:**
- Judul: Kompas yang Tidak Melompat di Utara
- Satu kalimat: Matematika sudut melingkar membuat arah kompas dan cone peta bergerak halus.
- Tiga highlight:
  - Delta terpendek pada lingkaran 360 derajat.
  - Low-pass filter di unit circle.
  - Logika murni dan bisa diuji tanpa sensor.

**Presentation narration:**
"Kompas tidak bisa diolah dengan matematika biasa. Kalau Anda di 350 derajat
lalu membaca 10 derajat, selisih sebenarnya cuma 20 derajat melewati utara,
bukan 340 derajat. Fungsi ini menghitung delta terpendek di lingkaran, lalu
memakainya untuk filter low-pass yang bekerja di unit circle. Hasilnya, jarum
kompas dan cone arah di peta bergerak halus dan tidak melompat saat melewati
utara. Karena logikanya murni, kami bisa mengujinya tanpa perangkat fisik."

**Visual recommendation:**
Rekaman layar mode Follow Heading: peta berputar mengikuti arah perangkat saat
diputar melewati utara, dengan cone arah yang bergerak mulus.

---

## 3. Final Ranking

| Peringkat | Fitur | Signifikansi Produk | Kompleksitas | Orisinalitas | Integrasi | Mudah Dijelaskan | Potensi Visual |
|-----------|-------|---------------------|--------------|--------------|-----------|------------------|----------------|
| 1 | Itinerary feasibility | Tinggi | Tinggi | Tinggi | Tinggi | Tinggi | Tinggi |
| 2 | Lens image pipeline | Tinggi | Sedang | Sedang | Tinggi | Tinggi | Tinggi |
| 3 | Quest GPS + XP atomik | Tinggi | Tinggi | Tinggi | Tinggi | Sedang | Tinggi |
| 4 | Provider router | Sedang | Tinggi | Tinggi | Sedang | Sedang | Rendah |
| 5 | Smart Explore tool calling | Tinggi | Tinggi | Tinggi | Tinggi | Sedang | Tinggi |
| 6 | Heading math | Sedang | Sedang | Sedang | Tinggi | Tinggi | Tinggi |

---

## 4. Rekomendasi Kombinasi Slide

### Jika hanya 2 slide kode

1. Itinerary feasibility (backend, dampak produk terbesar)
2. Quest GPS check-in dan XP atomik (Android, sensor plus integritas data)

Alasan: satu slide menunjukkan kecerdasan backend yang menghasilkan rencana
nyata, satu lagi menunjukkan kedalaman mobile dengan sensor dan transaksi.
Kombinasi ini sudah mencakup kedua sisi.

### Jika 3 slide kode

1. Itinerary feasibility
2. Quest GPS check-in dan XP atomik
3. Lens image pipeline

Alasan: menambahkan pipeline gambar menunjukkan kompetensi Android-native
(privasi, memori, EXIF) yang langsung terlihat pada demo kamera.

### Jika 4 slide kode

1. Itinerary feasibility
2. Quest GPS check-in dan XP atomik
3. Lens image pipeline
4. Provider router

Alasan: slide keempat menjelaskan mengapa sistem tetap andal dan fleksibel
secara arsitektur, tanpa memakan banyak waktu visual.

---

## 5. Catatan Penyusunan

- Seluruh kode berasal dari repository saat ini.
- Beberapa blok dipotong dari fungsi yang lebih panjang; bagian yang dihilangkan
  adalah penanganan error, logging, dan validasi sekitar. Perilaku inti tetap
  dipertahankan.
- Blok yang dipotong ditandai sebagai kutipan terpilih, bukan salinan utuh fungsi.
- Tidak ada nilai rahasia yang disertakan.
