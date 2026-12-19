(() => {
  const GENRES = [
    { id: "trending", label: "Trending", query: "top hits pop 2025" },
    { id: "synthwave", label: "Synthwave", query: "synthwave retrowave night" },
    { id: "lofi", label: "Lo-Fi", query: "lofi chill beats study" },
    { id: "indie", label: "Indie", query: "indie alternative dream pop" },
    { id: "jazz", label: "Late Jazz", query: "late night smooth jazz" },
    { id: "electronic", label: "Electronic", query: "electronic house melodic" },
  ];

  const chipsEl = document.getElementById("genreChips");
  const trackListEl = document.getElementById("trackList");
  const statusEl = document.getElementById("statusMsg");
  const searchForm = document.getElementById("searchForm");
  const searchInput = document.getElementById("searchInput");

  const audio = document.getElementById("audioPlayer");
  const deckCover = document.getElementById("deckCover");
  const deckTag = document.getElementById("deckTag");
  const deckTitle = document.getElementById("deckTitle");
  const deckArtist = document.getElementById("deckArtist");
  const playPauseBtn = document.getElementById("playPauseBtn");
  const prevBtn = document.getElementById("prevBtn");
  const nextBtn = document.getElementById("nextBtn");
  const progressSlider = document.getElementById("progressSlider");
  const timeCurrent = document.getElementById("timeCurrent");
  const timeTotal = document.getElementById("timeTotal");

  let tracks = [];
  let currentIndex = -1;
  let activeGenreId = GENRES[0].id;
  let isSeeking = false;

  function formatTime(sec) {
    const safe = Math.max(0, Math.floor(sec || 0));
    const m = Math.floor(safe / 60);
    const s = String(safe % 60).padStart(2, "0");
    return `${m}:${s}`;
  }

  function renderChips() {
    chipsEl.textContent = "";
    GENRES.forEach((g) => {
      const btn = document.createElement("button");
      btn.type = "button";
      btn.className = "chip" + (g.id === activeGenreId ? " active" : "");
      btn.textContent = g.label;
      btn.setAttribute("role", "tab");
      btn.setAttribute("aria-selected", g.id === activeGenreId ? "true" : "false");
      btn.addEventListener("click", () => {
        activeGenreId = g.id;
        searchInput.value = "";
        renderChips();
        fetchTracks(g.query, g.label);
      });
      chipsEl.appendChild(btn);
    });
  }

  function renderTracks() {
    trackListEl.textContent = "";
    tracks.forEach((t, idx) => {
      const row = document.createElement("button");
      row.type = "button";
      row.className = "track-row" + (idx === currentIndex ? " active" : "");

      const img = document.createElement("img");
      img.className = "track-thumb";
      img.src = t.artworkUrl;
      img.alt = "";
      img.loading = "lazy";

      const info = document.createElement("div");
      info.className = "track-info";

      const name = document.createElement("div");
      name.className = "track-name";
      name.textContent = t.title;

      const sub = document.createElement("div");
      sub.className = "track-sub";
      sub.textContent = t.artist;

      info.appendChild(name);
      info.appendChild(sub);
      row.appendChild(img);
      row.appendChild(info);

      row.addEventListener("click", () => {
        if (idx === currentIndex && !audio.paused) {
          audio.pause();
        } else if (idx === currentIndex && audio.src) {
          audio.play().catch(() => {});
        } else {
          playTrack(idx);
        }
      });

      trackListEl.appendChild(row);
    });
  }

  function updateDeckUI() {
    const t = tracks[currentIndex];
    if (t) {
      deckCover.src = t.artworkUrl || "assets/cover.jpg";
      deckTitle.textContent = t.title;
      deckArtist.textContent = t.album ? `${t.artist} · ${t.album}` : t.artist;
      deckTag.textContent = audio.paused ? "PAUSED · 30S PREVIEW" : "PLAYING · 30S PREVIEW";
    }
    playPauseBtn.textContent = audio.paused ? "\u25B6" : "\u275A\u275A";
    renderTracks();
  }

  function playTrack(idx) {
    if (idx < 0 || idx >= tracks.length) return;
    currentIndex = idx;
    const t = tracks[idx];
    audio.src = t.previewUrl;
    audio.currentTime = 0;
    progressSlider.value = "0";
    timeCurrent.textContent = "0:00";
    audio.play().then(updateDeckUI).catch(() => {
      statusEl.textContent = "Tap play to start audio preview.";
      updateDeckUI();
    });
  }

  async function fetchTracks(query, label) {
    statusEl.textContent = `Loading ${label || query}...`;
    try {
      const url = `https://itunes.apple.com/search?term=${encodeURIComponent(query)}&media=music&entity=song&limit=12&country=us`;
      const res = await fetch(url);
      if (!res.ok) throw new Error("Network error");
      const json = await res.json();
      const mapped = (json.results || [])
        .filter((item) => item && item.previewUrl && item.trackName && item.artistName)
        .map((item) => ({
          id: String(item.trackId || item.trackName),
          title: item.trackName,
          artist: item.artistName,
          album: item.collectionName || "",
          artworkUrl: (item.artworkUrl100 || "").replace("100x100bb.jpg", "600x600bb.jpg") || "assets/cover.jpg",
          previewUrl: item.previewUrl,
        }));
      tracks = mapped;
      currentIndex = mapped.length ? 0 : -1;
      if (mapped.length) {
        statusEl.textContent = `${mapped.length} live studio previews ready`;
        const first = mapped[0];
        deckCover.src = first.artworkUrl;
        deckTitle.textContent = first.title;
        deckArtist.textContent = first.album ? `${first.artist} · ${first.album}` : first.artist;
        deckTag.textContent = "READY · 30S PREVIEW";
        audio.pause();
        audio.src = first.previewUrl;
      } else {
        statusEl.textContent = "No previews found. Try another search.";
      }
      renderTracks();
    } catch (_) {
      statusEl.textContent = "Offline or catalog unavailable right now. Please try again.";
      tracks = [];
      renderTracks();
    }
  }

  searchForm.addEventListener("submit", (e) => {
    e.preventDefault();
    const q = searchInput.value.trim();
    if (!q) return;
    activeGenreId = "";
    renderChips();
    fetchTracks(q, `"${q}"`);
  });

  playPauseBtn.addEventListener("click", () => {
    if (!tracks.length) return;
    if (currentIndex < 0) {
      playTrack(0);
      return;
    }
    if (audio.paused) {
      audio.play().catch(() => {});
    } else {
      audio.pause();
    }
  });

  prevBtn.addEventListener("click", () => {
    if (!tracks.length) return;
    playTrack((currentIndex - 1 + tracks.length) % tracks.length);
  });

  nextBtn.addEventListener("click", () => {
    if (!tracks.length) return;
    playTrack((currentIndex + 1) % tracks.length);
  });

  audio.addEventListener("play", updateDeckUI);
  audio.addEventListener("pause", updateDeckUI);
  audio.addEventListener("ended", () => {
    if (tracks.length > 1) {
      playTrack((currentIndex + 1) % tracks.length);
    }
  });

  audio.addEventListener("timeupdate", () => {
    if (isSeeking || !audio.duration) return;
    const pct = (audio.currentTime / audio.duration) * 100;
    progressSlider.value = String(Math.min(100, Math.max(0, pct)));
    timeCurrent.textContent = formatTime(audio.currentTime);
    timeTotal.textContent = formatTime(audio.duration);
  });

  progressSlider.addEventListener("input", () => {
    isSeeking = true;
    if (audio.duration) {
      timeCurrent.textContent = formatTime((Number(progressSlider.value) / 100) * audio.duration);
    }
  });

  progressSlider.addEventListener("change", () => {
    if (audio.duration) {
      audio.currentTime = (Number(progressSlider.value) / 100) * audio.duration;
    }
    isSeeking = false;
  });

  renderChips();
  fetchTracks(GENRES[0].query, GENRES[0].label);
})();
