import { isSafeSvg, parseSafeSvg, sanitizeSvgMarkup } from './svg-security';

describe('svg-security', () => {
  const validSvg =
    '<svg xmlns="http://www.w3.org/2000/svg" width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2"><circle cx="12" cy="12" r="10"></circle><path d="M12 8v4"></path></svg>';

  it('parses and sanitizes safe geometric SVG icons', () => {
    const parsed = parseSafeSvg(validSvg);
    expect(parsed).not.toBeNull();
    expect(parsed?.elements.length).toBe(2);
    expect(parsed?.elements[0].tag).toBe('circle');
    expect(parsed?.elements[1].tag).toBe('path');
    expect(isSafeSvg(validSvg)).toBe(true);
    expect(sanitizeSvgMarkup(validSvg)).toContain('<circle cx="12" cy="12" r="10"></circle>');
  });

  it('rejects SVG containing script tags or event handler attributes', () => {
    const withScript = '<svg viewBox="0 0 24 24"><script>alert(1)</script><circle cx="12" cy="12" r="5"/></svg>';
    const withOnload = '<svg viewBox="0 0 24 24" onload="alert(1)"><circle cx="12" cy="12" r="5"/></svg>';
    const withChildOnClick = '<svg viewBox="0 0 24 24"><path d="M0 0" onclick="alert(1)"/></svg>';

    expect(parseSafeSvg(withScript)).toBeNull();
    expect(parseSafeSvg(withOnload)).toBeNull();
    expect(parseSafeSvg(withChildOnClick)).toBeNull();
    expect(sanitizeSvgMarkup(withScript)).toBeNull();
  });

  it('rejects foreignObject, iframe, style attributes, and javascript URIs', () => {
    const withForeignObject =
      '<svg viewBox="0 0 24 24"><foreignObject><body xmlns="http://www.w3.org/1999/xhtml"><img src=x onerror=alert(1)></body></foreignObject></svg>';
    const withStyle = '<svg viewBox="0 0 24 24"><path d="M0 0" style="background:url(javascript:alert(1))"/></svg>';
    const withJavascriptHref = '<svg viewBox="0 0 24 24"><a href="javascript:alert(1)"><circle cx="1" cy="1" r="1"/></a></svg>';

    expect(parseSafeSvg(withForeignObject)).toBeNull();
    expect(parseSafeSvg(withStyle)).toBeNull();
    expect(parseSafeSvg(withJavascriptHref)).toBeNull();
  });
});
