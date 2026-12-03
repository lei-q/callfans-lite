import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { openRouteInNewWindow, openWindow } from '../window';

function mockLocation(href: string) {
  vi.stubGlobal('location', new URL(href));
}

describe('openWindow', () => {
  let originalOpen: typeof window.open;

  beforeEach(() => {
    originalOpen = window.open;
  });

  afterEach(() => {
    window.open = originalOpen;
    vi.unstubAllGlobals();
  });

  it('should call window.open with correct arguments', () => {
    const url = 'https://example.com';
    const options = { noopener: true, noreferrer: true, target: '_blank' };

    window.open = vi.fn();

    openWindow(url, options);

    expect(window.open).toHaveBeenCalledWith(
      url,
      options.target,
      'noopener=yes,noreferrer=yes',
    );
  });
});

describe('openRouteInNewWindow', () => {
  let originalOpen: typeof window.open;

  beforeEach(() => {
    originalOpen = window.open;
    window.open = vi.fn();
  });

  afterEach(() => {
    window.open = originalOpen;
    vi.unstubAllGlobals();
  });

  it('should open hash route without duplicating path in pathname', () => {
    mockLocation('https://example.com/social_web_v2/#/foo');

    openRouteInNewWindow('/bar');

    expect(window.open).toHaveBeenCalledWith(
      'https://example.com/social_web_v2/#/bar',
      '_blank',
      'noopener=yes,noreferrer=yes',
    );
  });

  it('should open history route without hash suffix', () => {
    mockLocation('http://localhost:5999/foo');

    openRouteInNewWindow('/bar');

    expect(window.open).toHaveBeenCalledWith(
      'http://localhost:5999/bar',
      '_blank',
      'noopener=yes,noreferrer=yes',
    );
  });

  it('should keep deploy base for history sub-path deploy', () => {
    mockLocation('http://localhost:5999/social_web_v2/foo');

    openRouteInNewWindow('/bar?id=1');

    expect(window.open).toHaveBeenCalledWith(
      'http://localhost:5999/social_web_v2/bar?id=1',
      '_blank',
      'noopener=yes,noreferrer=yes',
    );
  });
});
