// Latest release download links, and gentle reveal-on-scroll.
(() => {
  const RELEASES = 'https://github.com/spwnflwr/Kiku/releases/latest';
  const REPO_API = 'https://api.github.com/repos/spwnflwr/Kiku/releases/latest';

  // Point each platform button at the newest file for that platform.
  fetch(REPO_API, { headers: { Accept: 'application/vnd.github+json' } })
    .then((res) => (res.ok ? res.json() : Promise.reject(new Error('release lookup failed'))))
    .then((release) => {
      const assets = release.assets ?? [];
      const pick = {
        android: assets.find((a) => /\.apk$/i.test(a.name)),
        iphone: assets.find((a) => /\.ipa$/i.test(a.name) && /unsigned/i.test(a.name)) ?? assets.find((a) => /\.ipa$/i.test(a.name)),
        windows: assets.find((a) => /\.exe$/i.test(a.name)),
      };
      for (const [key, asset] of Object.entries(pick)) {
        if (!asset) continue;
        const link = document.querySelector(`[data-download="${key}"]`);
        const meta = document.querySelector(`[data-meta="${key}"]`);
        if (link) link.href = asset.browser_download_url;
        if (meta) meta.textContent = `${release.tag_name} · ${(asset.size / 1048576).toFixed(1)} MB`;
      }
      const hero = document.querySelector('.hero-actions .btn-primary');
      if (hero && release.tag_name) hero.lastElementChild.textContent = `Download ${release.tag_name}`;
    })
    .catch(() => {
      // Offline or rate-limited: the buttons already go to the releases page.
      for (const meta of document.querySelectorAll('.dl-meta')) meta.textContent = 'Open the latest release on GitHub';
    });

  // Same page links must not keep the offline release URL stale.
  for (const a of document.querySelectorAll('a[target="_blank"]')) a.rel = 'noopener';

  const year = document.getElementById('year');
  if (year) year.textContent = new Date().getFullYear();

  const items = document.querySelectorAll('.reveal');
  const reduced = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  if (reduced || !('IntersectionObserver' in window)) {
    items.forEach((el) => el.classList.add('in'));
  } else {
    const observer = new IntersectionObserver((entries) => {
      for (const entry of entries) {
        if (!entry.isIntersecting) continue;
        entry.target.classList.add('in');
        observer.unobserve(entry.target);
      }
    }, { rootMargin: '0px 0px -8% 0px', threshold: 0.08 });
    items.forEach((el) => observer.observe(el));
  }
})();
