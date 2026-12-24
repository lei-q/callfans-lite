import { defineStore } from 'pinia';

import { formatDateTime } from '#/utils/date';

interface LicenseStatePayload {
  licenseExpireDate?: null | string;
  licenseState?: string;
}

export const useLicenseStore = defineStore('license', {
  state: () => ({
    licenseExpireDate: '',
    licenseState: '',
  }),
  actions: {
    setLicenseState(res: LicenseStatePayload) {
      this.licenseState = res.licenseState || '';
      if (res.licenseExpireDate) {
        this.licenseExpireDate = String(formatDateTime(res.licenseExpireDate));
      }
    },
  },
});
