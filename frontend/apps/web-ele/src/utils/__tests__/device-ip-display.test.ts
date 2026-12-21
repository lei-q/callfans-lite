import { describe, expect, it } from 'vitest';

import { deviceIpDisplay } from '../device-ip-display';

describe('deviceIpDisplay', () => {
  it.each(['1', '67', '', '256.3.4.5', '192.168.0', null])(
    'hides invalid AIBOX address %s',
    (ip) => {
      expect(deviceIpDisplay(ip, 'AIBOX_L02')).toBe('-');
    },
  );
  it.each(['10.0.0.1', '2001:db8::2'])('keeps valid address %s', (ip) => {
    expect(deviceIpDisplay(ip, 'AIBOX_L02')).toBe(ip);
  });
  it('preserves phone serials', () => {
    expect(deviceIpDisplay('67', 'REAL_MOBILE')).toBe('67');
  });
});
