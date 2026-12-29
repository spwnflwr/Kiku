// Latest release download links, and a light reveal on scroll.
(() => {
  const REPO_API = 'https://api.github.com/repos/spwnflwr/Kiku/releases/latest';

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
      const heroLabel = document.querySelector('[data-hero-label]');
      if (heroLabel && release.tag_name) heroLabel.textContent = `Download ${release.tag_name}`;
    })
    .catch(() => {
      // Offline or rate-limited: the buttons already go to the releases page.
      for (const meta of document.querySelectorAll('[data-meta]')) meta.textContent = 'Open the latest release on GitHub';
    });

  for (const a of document.querySelectorAll('a[target="_blank"]')) a.rel = 'noopener';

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
    }, { rootMargin: '0px 0px -6% 0px', threshold: 0.06 });
    items.forEach((el) => observer.observe(el));
  }
})();
