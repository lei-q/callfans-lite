import { $t } from '@vben/locales';

export const widgetConfigList = [
  {
    type: 'audio',
    label: $t('wcm.audioLabel'),
    name: $t('wcm.audioLabel'),
    icon: '🎵',
    color: '#52c41a',
    data: { name: $t('wcm.audioLabel') },
  },
  {
    type: 'image',
    label: $t('wcm.imageLabel'),
    name: $t('wcm.imageLabel'),
    icon: '🖼️',
    color: '#1890ff',
    data: { name: $t('wcm.imageLabel') },
  },
  {
    type: 'video',
    label: $t('wcm.videoLabel'),
    name: $t('wcm.videoLabel'),
    icon: '🎬',
    color: '#1890ff',
    data: { name: $t('wcm.videoLabel') },
  },
  {
    type: 'document',
    label: $t('wcm.documentLabel'),
    name: $t('wcm.documentLabel'),
    icon: '📄',
    color: '#faad14',
    data: { name: $t('wcm.documentLabel'), t: '', f: '' },
  },
  {
    type: 'text',
    label: $t('wcm.textLabel'),
    name: $t('wcm.textLabel'),
    icon: '📝',
    color: '#722ed1',
    data: { name: $t('wcm.textLabel'), text: $t('wcm.pleaseEnterText') },
  },
];

export default widgetConfigList;
