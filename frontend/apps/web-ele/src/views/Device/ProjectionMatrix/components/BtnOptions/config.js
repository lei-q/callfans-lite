export const btnList = ($t) => [
  {
    children: [],
    content: $t('projectionMatrix.btnOptions.moreFunctions'),
    icon: 'icon-gengduo1',
    name: 'attr1',
  },
  {
    children: [],
    content: $t('projectionMatrix.btnOptions.adbCommand'),
    icon: 'icon-adb',
    name: 'attr2',
  },
  {
    content: $t('projectionMatrix.btnOptions.executeTask'),
    icon: 'icon-renwuzhihang',
    name: 'attr3',
  },
];

export const sliderList = ($t) => [
  {
    defaultValue: 134,
    key: 'attr1',
    label: $t('projectionMatrix.btnOptions.adjustSmallScreenSize'),
    max: 590,
    min: 120,
  },
  {
    defaultValue: 390,
    key: 'attr2',
    label: $t('projectionMatrix.btnOptions.adjustLargeScreenSize'),
    max: 590,
    min: 300,
  },
];
