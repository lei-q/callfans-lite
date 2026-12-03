import { $t } from '@vben/locales';

export function columns() {
  return [
    {
      type: 'inputNumber',
      label: $t('locationForm.longitude'),
      prop: 'emu_location_lon',
      min: -180,
      max: 180,
      precision: 15,
      placeholder: $t('locationForm.pleaseInputLongitude'),
    },
    {
      type: 'inputNumber',
      label: $t('locationForm.latitude'),
      prop: 'emu_location_lat',
      min: -90,
      max: 90,
      precision: 15,
      placeholder: $t('locationForm.pleaseInputLatitude'),
    },
    {
      type: 'input',
      label: $t('locationForm.altitude'),
      prop: 'emu_location_alt',
      placeholder: $t('locationForm.pleaseInputAltitude'),
    },
  ];
}

export function rules() {
  return {
    emu_location_lon: [{ required: true, message: $t('locationForm.pleaseInputLongitude') }],
    emu_location_lat: [{ required: true, message: $t('locationForm.pleaseInputLatitude') }],
  };
}
