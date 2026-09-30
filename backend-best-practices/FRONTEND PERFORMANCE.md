# Frontend Performance Best Practices

Detailed list of best practices to improve your frontend performance.

---

## High Priority

* Keep your page weight < 1500 KB (ideally < 500 KB).
* Keep your page load time < 3 seconds.
* Enable **GZIP / Brotli** compression.
* Minimize **HTTP Requests**.
* Compress your images / keep the image count low.
* Set **HTTP cache headers** properly.
* Keep the **Time To First Byte (TTFB)** < 1.3 seconds.
* **Non-Blocking JavaScript:** Use `async` / `defer`.
* Minify your JavaScript.
* **Minified CSS:** Remove comments, whitespaces, etc.
* Inline the **Critical CSS** (above-the-fold CSS).
* Ensure CSS files are non-blocking.
* Use **HTTPS** on your website.
* Choose your image format appropriately.
* Avoid requesting unreachable files (**404 errors**).
* Serve files from the same protocol.
* Minimize the number of `iframe`s.
* Avoid embedded / inline CSS.
* Analyze stylesheet complexity.

---

## Medium Priority

* **Minified HTML:** Remove comments and whitespaces.
* Use a **Content Delivery Network (CDN)**.
* Prefer vector images (e.g., SVG) over bitmap images.
* Set `width` and `height` attributes on images (maintain aspect ratio).
* Avoid using **Base64** images.
* Load offscreen images lazily (`loading="lazy"`).
* Ensure you serve images close to display size.
* Avoid multiple inline JavaScript `<script>` snippets.
* Keep your dependencies up to date.
* Check for performance bottlenecks in JavaScript files.
* Use **Service Workers** for caching and heavy tasks.
* Keep cookie size < 4096 bytes and count < 20.

---

## Low Priority

* Pre-load URLs where possible (`<link rel="preload">`).
* Concatenate CSS into a single file.
* Remove unused CSS.
* Use the **WOFF2** font format.
* Use `preconnect` to load fonts faster.
* Keep web font sizes under 300 KB.
* Prevent **Flash of Unstyled Text (FOUT)** or Invisible Text (FOIT).
* Keep an eye on the size of third-party dependencies.

---

## Performance Tools

* **PageSpeed Insights**
* **Lighthouse**
* **WebPageTest**
* **Chrome DevTools**
* **Bundlephobia**
* **Squoosh.app**