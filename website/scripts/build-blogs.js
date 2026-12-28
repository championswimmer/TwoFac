import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import matter from 'gray-matter';
import { marked } from 'marked';

const __filename = fileURLToPath(import.meta.url);
const __dirname = path.dirname(__filename);
const websiteDir = path.resolve(__dirname, '..');
const publicDir = path.join(websiteDir, 'public');
const blogsDir = path.resolve(websiteDir, '..', 'docs', 'blogs');
const imgSrcDir = path.join(blogsDir, 'img');
const imgDestDir = path.join(websiteDir, 'public', 'images', 'blogs');
const dataDir = path.join(websiteDir, 'src', 'data');
const outputFile = path.join(dataDir, 'blogs.json');

function readRequiredString(frontmatter, field, file) {
  if (typeof frontmatter[field] !== 'string' || !frontmatter[field].trim()) {
    throw new Error(`${field} is required in ${file}`);
  }

  return frontmatter[field].trim();
}

function escapeHtml(value) {
  return String(value)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function readImageMetadata(filePath) {
  const buffer = fs.readFileSync(filePath);

  if (
    buffer.length >= 24 &&
    buffer.subarray(0, 8).equals(Buffer.from([137, 80, 78, 71, 13, 10, 26, 10]))
  ) {
    return {
      width: buffer.readUInt32BE(16),
      height: buffer.readUInt32BE(20),
      type: 'image/png',
    };
  }

  if (buffer.length >= 10 && buffer[0] === 0xff && buffer[1] === 0xd8) {
    let offset = 2;
    const startOfFrameMarkers = new Set([
      0xc0, 0xc1, 0xc2, 0xc3, 0xc5, 0xc6, 0xc7, 0xc9, 0xca, 0xcb, 0xcd, 0xce, 0xcf,
    ]);

    while (offset + 4 < buffer.length) {
      if (buffer[offset] !== 0xff) {
        offset++;
        continue;
      }

      const marker = buffer[offset + 1];
      const segmentLength = buffer.readUInt16BE(offset + 2);
      if (startOfFrameMarkers.has(marker) && segmentLength >= 7) {
        return {
          width: buffer.readUInt16BE(offset + 7),
          height: buffer.readUInt16BE(offset + 5),
          type: 'image/jpeg',
        };
      }

      if (marker === 0xda || marker === 0xd9 || segmentLength < 2) {
        break;
      }
      offset += 2 + segmentLength;
    }
  }

  if (
    buffer.length >= 12 &&
    buffer.toString('ascii', 0, 3) === 'GIF' &&
    buffer.toString('ascii', 3, 6).match(/^8[79]a$/)
  ) {
    return {
      width: buffer.readUInt16LE(6),
      height: buffer.readUInt16LE(8),
      type: 'image/gif',
    };
  }

  if (
    buffer.length >= 30 &&
    buffer.toString('ascii', 0, 4) === 'RIFF' &&
    buffer.toString('ascii', 8, 12) === 'WEBP'
  ) {
    const format = buffer.toString('ascii', 12, 16);
    if (format === 'VP8X') {
      return {
        width: 1 + buffer.readUIntLE(24, 3),
        height: 1 + buffer.readUIntLE(27, 3),
        type: 'image/webp',
      };
    }
    if (format === 'VP8 ' && buffer.subarray(23, 26).equals(Buffer.from([0x9d, 0x01, 0x2a]))) {
      return {
        width: buffer.readUInt16LE(26) & 0x3fff,
        height: buffer.readUInt16LE(28) & 0x3fff,
        type: 'image/webp',
      };
    }
    if (format === 'VP8L' && buffer[20] === 0x2f) {
      const bits = buffer.readUInt32LE(21);
      return {
        width: (bits & 0x3fff) + 1,
        height: ((bits >>> 14) & 0x3fff) + 1,
        type: 'image/webp',
      };
    }
  }

  return undefined;
}

let currentMarkdownFile = '';
let currentMarkdownImageCount = 0;
let currentMarkdownBlogTitle = '';
let currentMarkdownSectionTitle = '';

function resolveLocalBlogImage(href, markdownFile) {
  if (!href.startsWith('./img/')) {
    return null;
  }

  const sourcePath = path.resolve(path.dirname(markdownFile), href);
  const relativeToImageDir = path.relative(imgSrcDir, sourcePath);
  if (
    relativeToImageDir.startsWith(`..${path.sep}`)
    || path.isAbsolute(relativeToImageDir)
  ) {
    throw new Error(
      `Blog image path escapes docs/blogs/img in ${path.basename(markdownFile)}: ${href}`,
    );
  }

  if (!fs.existsSync(sourcePath) || !fs.statSync(sourcePath).isFile()) {
    throw new Error(
      `Blog image does not exist for ${path.basename(markdownFile)}: ${href}`,
    );
  }

  return {
    sourcePath,
    publicHref: `/images/blogs/${relativeToImageDir.split(path.sep).join('/')}`,
    metadata: readImageMetadata(sourcePath),
  };
}

const renderer = new marked.Renderer();
const defaultCodeRenderer = renderer.code.bind(renderer);
const defaultHeadingRenderer = renderer.heading;

renderer.code = (token) => {
  const normalizedLang = token.lang?.match(/\S+/)?.[0]?.toLowerCase();

  if (normalizedLang === 'mermaid') {
    const diagramSource = token.text.replace(/\n$/, '');
    const diagramTitle = currentMarkdownSectionTitle || currentMarkdownBlogTitle;
    return `<pre class="mermaid" data-mermaid-title="${escapeHtml(diagramTitle)}">${escapeHtml(diagramSource)}</pre>\n`;
  }

  return defaultCodeRenderer(token);
};

renderer.heading = function (token) {
  currentMarkdownSectionTitle = token.text
    .replace(/<[^>]*>/g, '')
    .replace(/[`*_~]/g, '')
    .trim();
  return defaultHeadingRenderer.call(this, token);
};

renderer.image = (token) => {
  const alt = token.text?.trim();
  if (!alt) {
    throw new Error(
      `Image alt text is required in ${path.basename(currentMarkdownFile)}`,
    );
  }

  const localImage = resolveLocalBlogImage(token.href, currentMarkdownFile);
  const src = localImage?.publicHref ?? token.href;
  const isFirstImage = currentMarkdownImageCount === 0;
  currentMarkdownImageCount++;
  const attributes = [
    `src="${escapeHtml(src)}"`,
    `alt="${escapeHtml(alt)}"`,
    `loading="${isFirstImage ? 'eager' : 'lazy'}"`,
    'decoding="async"',
  ];

  if (isFirstImage) {
    attributes.push('fetchpriority="high"');
  }

  if (localImage?.metadata) {
    attributes.push(`width="${localImage.metadata.width}"`);
    attributes.push(`height="${localImage.metadata.height}"`);
  }

  if (token.title) {
    attributes.push(`title="${escapeHtml(token.title)}"`);
  }

  return `<img ${attributes.join(' ')}>\n`;
};

marked.use({ renderer });

// Ensure output directories exist
fs.rmSync(imgDestDir, { recursive: true, force: true });
fs.mkdirSync(imgDestDir, { recursive: true });
fs.mkdirSync(dataDir, { recursive: true });

// Copy blog images
if (fs.existsSync(imgSrcDir)) {
  const supportedExtensions = new Set(['.avif', '.gif', '.jpeg', '.jpg', '.png', '.webp']);
  const images = fs
    .readdirSync(imgSrcDir)
    .filter((image) => supportedExtensions.has(path.extname(image).toLowerCase()))
    .sort();
  for (const img of images) {
    fs.copyFileSync(path.join(imgSrcDir, img), path.join(imgDestDir, img));
  }
  console.log(`Copied ${images.length} images to public/images/blogs/`);
}

// Process markdown files
const mdFiles = fs.readdirSync(blogsDir).filter((f) => f.endsWith('.md'));
const blogs = [];

for (const file of mdFiles) {
  currentMarkdownFile = path.join(blogsDir, file);
  currentMarkdownImageCount = 0;
  const raw = fs.readFileSync(currentMarkdownFile, 'utf-8');
  const { data: frontmatter, content } = matter(raw);
  currentMarkdownBlogTitle = readRequiredString(frontmatter, 'title', file);
  currentMarkdownSectionTitle = '';

  // Convert markdown to HTML
  const html = marked.parse(content);

  // Parse tags from comma-separated string to array
  const tags = frontmatter.tags
    ? String(frontmatter.tags)
        .split(',')
        .map((t) => t.trim())
        .filter(Boolean)
    : [];

  // Generate plain-text excerpt (first 200 chars)
  const plainText = html
    .replace(/<[^>]+>/g, '')
    .replace(/\s+/g, ' ')
    .trim();
  const excerpt = plainText.slice(0, 200);

  const blog = {
    slug: frontmatter.slug,
    title: frontmatter.title,
    datePublished: new Date(frontmatter.datePublished).toISOString(),
    tags,
    content: html,
    excerpt,
    author: readRequiredString(frontmatter, 'author', file),
    authorUrl: readRequiredString(frontmatter, 'authorUrl', file),
  };

  try {
    const authorUrl = new URL(blog.authorUrl);
    if (!['http:', 'https:'].includes(authorUrl.protocol)) {
      throw new Error('unsupported protocol');
    }
  } catch {
    throw new Error(`authorUrl must be an absolute HTTP(S) URL in ${file}`);
  }

  if (frontmatter.dateModified) {
    blog.dateModified = new Date(frontmatter.dateModified).toISOString();
  }

  if (frontmatter.cover) {
    const coverAlt = String(frontmatter.coverAlt ?? '').trim();
    if (!coverAlt) {
      throw new Error(`Cover alt text is required in ${file}`);
    }

    const localCover = resolveLocalBlogImage(String(frontmatter.cover), currentMarkdownFile);
    blog.cover = localCover?.publicHref ?? frontmatter.cover;

    let metadata = localCover?.metadata;
    if (!metadata && blog.cover.startsWith('/')) {
      const imagePath = path.join(publicDir, blog.cover.replace(/^\//, ''));
      metadata = fs.existsSync(imagePath) ? readImageMetadata(imagePath) : undefined;
    }

    blog.coverAlt = coverAlt;
    if (metadata) {
      blog.coverWidth = metadata.width;
      blog.coverHeight = metadata.height;
      blog.coverType = metadata.type;
    }
  }

  blogs.push(blog);
}

// Sort newest first
blogs.sort((a, b) => new Date(b.datePublished).getTime() - new Date(a.datePublished).getTime());

fs.writeFileSync(outputFile, JSON.stringify(blogs, null, 2));
console.log(`Generated ${outputFile} with ${blogs.length} blog(s)`);
