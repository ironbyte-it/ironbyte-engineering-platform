export type AllowedSvgTag =
  | 'g'
  | 'path'
  | 'circle'
  | 'rect'
  | 'line'
  | 'polyline'
  | 'polygon'
  | 'ellipse';

export interface SafeSvgElement {
  tag: AllowedSvgTag;
  attrs: Record<string, string>;
}

export interface SafeSvgModel {
  viewBox: string;
  width: string;
  height: string;
  fill: string;
  stroke: string;
  strokeWidth: string;
  strokeLinecap: string;
  strokeLinejoin: string;
  preserveAspectRatio: string;
  elements: SafeSvgElement[];
}

const ALLOWED_CHILD_TAGS = new Set<AllowedSvgTag>([
  'g',
  'path',
  'circle',
  'rect',
  'line',
  'polyline',
  'polygon',
  'ellipse'
]);

const FORBIDDEN_TAG_REGEX =
  /<\s*\/?\s*(script|foreignobject|iframe|object|embed|link|style|meta|base|animate|animatetransform|set|use|image|a)\b/i;

const DANGEROUS_ATTR_OR_URI_REGEX =
  /\bon[a-z]+\s*=|javascript:|vbscript:|data\s*:|<\s*!|expression\s*\(/i;

const ALLOWED_ATTRS_BY_TAG: Record<AllowedSvgTag, Set<string>> = {
  g: new Set(['fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-linejoin', 'transform']),
  path: new Set(['d', 'fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-linejoin']),
  circle: new Set(['cx', 'cy', 'r', 'fill', 'stroke', 'stroke-width']),
  rect: new Set(['x', 'y', 'width', 'height', 'rx', 'ry', 'fill', 'stroke', 'stroke-width']),
  line: new Set(['x1', 'y1', 'x2', 'y2', 'stroke', 'stroke-width', 'stroke-linecap']),
  polyline: new Set(['points', 'fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-linejoin']),
  polygon: new Set(['points', 'fill', 'stroke', 'stroke-width', 'stroke-linecap', 'stroke-linejoin']),
  ellipse: new Set(['cx', 'cy', 'rx', 'ry', 'fill', 'stroke', 'stroke-width'])
};

const SAFE_NUMBER_OR_PERCENT_REGEX = /^-?\d+(\.\d+)?(%|px)?$/;
const SAFE_COLOR_REGEX = /^(none|currentColor|#[0-9a-fA-F]{3,8}|[a-zA-Z]{3,20})$/;
const SAFE_PATH_REGEX = /^[mMlLhHvVcCsSqQtTaAzZ0-9.,+\-\s]+$/;
const SAFE_POINTS_REGEX = /^[0-9.,+\-\s]+$/;
const SAFE_LINECAP_REGEX = /^(butt|round|square|inherit)$/;
const SAFE_LINEJOIN_REGEX = /^(miter|round|bevel|inherit)$/;
const SAFE_VIEWBOX_REGEX = /^-?\d+(\.\d+)?\s+-?\d+(\.\d+)?\s+\d+(\.\d+)?\s+\d+(\.\d+)?$/;
const SAFE_TRANSFORM_REGEX = /^(translate|rotate|scale|matrix)\([0-9.,+\-\s]+\)$/;

function parseAttributes(attrString: string): Record<string, string> {
  const attrs: Record<string, string> = {};
  const attrRegex = /([a-zA-Z_:][\w:.-]*)\s*=\s*(?:"([^"]*)"|'([^']*)')/g;
  let match: RegExpExecArray | null;
  while ((match = attrRegex.exec(attrString)) !== null) {
    const name = match[1].toLowerCase();
    const value = (match[2] ?? match[3] ?? '').trim();
    attrs[name] = value;
  }
  return attrs;
}

function isSafeAttributeValue(name: string, value: string): boolean {
  if (!value || DANGEROUS_ATTR_OR_URI_REGEX.test(value)) {
    return false;
  }
  switch (name) {
    case 'd':
      return SAFE_PATH_REGEX.test(value);
    case 'points':
      return SAFE_POINTS_REGEX.test(value);
    case 'fill':
    case 'stroke':
      return SAFE_COLOR_REGEX.test(value);
    case 'stroke-linecap':
      return SAFE_LINECAP_REGEX.test(value);
    case 'stroke-linejoin':
      return SAFE_LINEJOIN_REGEX.test(value);
    case 'transform':
      return SAFE_TRANSFORM_REGEX.test(value);
    default:
      return SAFE_NUMBER_OR_PERCENT_REGEX.test(value);
  }
}

/**
 * Strictly parses and validates an SVG string against a tight allowlist of
 * geometric SVG tags and presentation attributes. Returns null on any unsafe
 * or malformed markup (scripts, event handlers, foreignObject, javascript: URIs, etc.).
 */
export function parseSafeSvg(rawSvg?: string | null): SafeSvgModel | null {
  if (!rawSvg || typeof rawSvg !== 'string') {
    return null;
  }

  const trimmed = rawSvg.trim();
  if (!trimmed || FORBIDDEN_TAG_REGEX.test(trimmed) || DANGEROUS_ATTR_OR_URI_REGEX.test(trimmed)) {
    return null;
  }

  const rootMatch = trimmed.match(/^<svg\b([^>]*)>([\s\S]*)<\/svg>$/i);
  if (!rootMatch) {
    return null;
  }

  const rootAttrs = parseAttributes(rootMatch[1]);
  const innerContent = rootMatch[2];

  const viewBox =
    rootAttrs['viewbox'] && SAFE_VIEWBOX_REGEX.test(rootAttrs['viewbox'])
      ? rootAttrs['viewbox']
      : '0 0 24 24';

  const width =
    rootAttrs['width'] && SAFE_NUMBER_OR_PERCENT_REGEX.test(rootAttrs['width'])
      ? rootAttrs['width']
      : '24';

  const height =
    rootAttrs['height'] && SAFE_NUMBER_OR_PERCENT_REGEX.test(rootAttrs['height'])
      ? rootAttrs['height']
      : '24';

  const fill =
    rootAttrs['fill'] && SAFE_COLOR_REGEX.test(rootAttrs['fill']) ? rootAttrs['fill'] : 'none';

  const stroke =
    rootAttrs['stroke'] && SAFE_COLOR_REGEX.test(rootAttrs['stroke'])
      ? rootAttrs['stroke']
      : 'currentColor';

  const strokeWidth =
    rootAttrs['stroke-width'] && SAFE_NUMBER_OR_PERCENT_REGEX.test(rootAttrs['stroke-width'])
      ? rootAttrs['stroke-width']
      : '2';

  const strokeLinecap =
    rootAttrs['stroke-linecap'] && SAFE_LINECAP_REGEX.test(rootAttrs['stroke-linecap'])
      ? rootAttrs['stroke-linecap']
      : 'round';

  const strokeLinejoin =
    rootAttrs['stroke-linejoin'] && SAFE_LINEJOIN_REGEX.test(rootAttrs['stroke-linejoin'])
      ? rootAttrs['stroke-linejoin']
      : 'round';

  const elements: SafeSvgElement[] = [];
  const tagRegex = /<\s*(\/?)\s*([a-zA-Z0-9:-]+)([^>]*)>/g;
  let tagMatch: RegExpExecArray | null;

  while ((tagMatch = tagRegex.exec(innerContent)) !== null) {
    const isClosing = tagMatch[1] === '/';
    const rawTag = tagMatch[2].toLowerCase() as AllowedSvgTag;
    const rawAttrPart = tagMatch[3] ?? '';

    if (!ALLOWED_CHILD_TAGS.has(rawTag)) {
      return null;
    }

    if (isClosing) {
      continue;
    }

    const parsedAttrs = parseAttributes(rawAttrPart);
    for (const [attrName, attrValue] of Object.entries(parsedAttrs)) {
      if (attrName.startsWith('on') || attrName === 'style' || attrName === 'href' || attrName === 'xlink:href') {
        return null;
      }
      if (!ALLOWED_ATTRS_BY_TAG[rawTag].has(attrName) || !isSafeAttributeValue(attrName, attrValue)) {
        return null;
      }
    }

    if (rawTag !== 'g') {
      elements.push({ tag: rawTag, attrs: parsedAttrs });
    }
  }

  if (elements.length === 0) {
    return null;
  }

  return {
    viewBox,
    width,
    height,
    fill,
    stroke,
    strokeWidth,
    strokeLinecap,
    strokeLinejoin,
    preserveAspectRatio: 'xMidYMid meet',
    elements
  };
}

export function isSafeSvg(rawSvg?: string | null): boolean {
  return parseSafeSvg(rawSvg) !== null;
}

/**
 * Reconstructs clean, canonical SVG markup from a validated SafeSvgModel.
 * Returns null if the input contains unsafe or unsupported content.
 */
export function sanitizeSvgMarkup(rawSvg?: string | null): string | null {
  const model = parseSafeSvg(rawSvg);
  if (!model) {
    return null;
  }

  const children = model.elements
    .map(el => {
      const attrList = Object.entries(el.attrs)
        .map(([k, v]) => `${k}="${v}"`)
        .join(' ');
      return `<${el.tag}${attrList ? ' ' + attrList : ''}></${el.tag}>`;
    })
    .join('');

  return `<svg xmlns="http://www.w3.org/2000/svg" width="${model.width}" height="${model.height}" viewBox="${model.viewBox}" fill="${model.fill}" stroke="${model.stroke}" stroke-width="${model.strokeWidth}" stroke-linecap="${model.strokeLinecap}" stroke-linejoin="${model.strokeLinejoin}" preserveAspectRatio="${model.preserveAspectRatio}">${children}</svg>`;
}
