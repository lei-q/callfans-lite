import { mount } from '@vue/test-utils';

import { describe, expect, it } from 'vitest';

import FooterBtn from '../index.vue';

const globalOptions = {
  mocks: { $t: (key: string) => key },
  stubs: {
    'el-tooltip': { template: '<div class="tooltip-stub"><slot /></div>' },
  },
};

describe('footerBtn 模式', () => {
  it('vmaos 模式保留与真机一致的五键布局，后两个禁用', () => {
    const wrapper = mount(FooterBtn, {
      props: { mode: 'vmaos' },
      global: globalOptions,
    });

    expect(wrapper.findAll('.control-btn')).toHaveLength(5);
    expect(wrapper.findAll('.control-btn.is-disabled')).toHaveLength(2);
    expect(wrapper.html()).toContain('icon-back');
    expect(wrapper.html()).toContain('icon-home');
    expect(wrapper.html()).toContain('icon-multitask');
    expect(wrapper.html()).toContain('icon-clear-speed');
    expect(wrapper.html()).toContain('icon-shezhi');
  });

  it('adb 模式保持原有五个键', () => {
    const wrapper = mount(FooterBtn, {
      props: { mode: 'adb' },
      global: globalOptions,
    });

    expect(wrapper.findAll('.control-btn')).toHaveLength(5);
    expect(wrapper.html()).toContain('icon-shezhi');
    expect(wrapper.html()).toContain('icon-clear-speed');
  });

  it('未传 mode 时默认 adb', () => {
    const wrapper = mount(FooterBtn, { global: globalOptions });
    expect(wrapper.findAll('.control-btn')).toHaveLength(5);
  });

  it('点击按钮仍抛出 pressKey 且 payload 结构不变', async () => {
    const wrapper = mount(FooterBtn, {
      props: { mode: 'vmaos' },
      global: globalOptions,
    });

    await wrapper.findAll('.control-btn')[0]!.trigger('click');

    const events = wrapper.emitted('pressKey');
    expect(events).toHaveLength(1);
    expect(events![0]![0]).toMatchObject({ key: 'AndroidBack' });
  });

  it('vmaos 模式按键顺序为 Back/Home/AppSwitch', async () => {
    const wrapper = mount(FooterBtn, {
      props: { mode: 'vmaos' },
      global: globalOptions,
    });

    const buttons = wrapper.findAll('.control-btn');
    for (const button of buttons) {
      await button.trigger('click');
    }

    expect(wrapper.emitted('pressKey')!.map((e) => (e[0] as any).key)).toEqual([
      'AndroidBack',
      'AndroidHome',
      'AndroidAppSwitch',
    ]);
  });
});
