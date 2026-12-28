---
name: Website SEO
status: Completed
progress:
  - "[x] Establish trailing-slash canonical route and sitemap policy"
  - "[x] Generate absolute canonical sitemap entries with only real optional metadata"
  - "[x] Validate complete SSG output, canonicals, indexing policy, sitemap coverage, and route drift"
  - "[x] Enforce canonical Open Graph, structured-data URLs, and internal href targets"
  - "[x] Validate SSG output in the landing-page deployment workflow"
  - "[x] Consolidate shared SEO/head metadata and canonical ownership"
  - "[x] Complete page, FAQ, blog, and structured-data enhancements"
  - "[x] Complete footer, navigation, and hub-page discovery links"
  - "[x] Complete blog/image SEO assets and BlogPage presentation updates"
  - "[x] Run the combined website SEO rollout and document deployment verification"
---

# Website SEO

## Streams

### Crawl, indexing, and SSG

Keep the route manifest authoritative for prerendering and sitemap generation. Canonical non-root paths end in `/`, only indexable routes enter the sitemap, and generated output must agree with the manifest. Static pages do not receive build-time `lastmod` values; blog posts retain their source publication dates.

Build-time validation covers every prerendered route, exact HTML output, canonical uniqueness and sitemap agreement, 404 `noindex` behavior, sitemap redirect variants, optional XML fields, and router drift.

### Shared head and page metadata

Coordinate canonical and social metadata ownership in the shared SEO composable and page-level metadata without changing the crawl stream's manifest policy.

### Structured data and content pages

Complete home, FAQ, blog, comparison, migration, and hub structured-data work in their content-focused stream.

### Discovery and media

Complete footer, navigation, hub-page, blog markdown, image asset, and BlogPage work while preserving the generated route and indexing contract.

## Validation

Run:

```bash
npm --prefix website run build
npm --prefix website run validate:ssg
```

The completed rollout passes these commands and verifies route-manifest, canonical, sitemap, router-drift, 404, structured-data, social-image, author, internal-link, and blog-image checks.
