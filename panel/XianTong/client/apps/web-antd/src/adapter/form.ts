import type {
  VbenFormProps as FormProps,
  VbenFormSchema as FormSchema,
} from '@vben/common-ui';

import type { ComponentPropsMap, ComponentType } from './component';

import { setupVbenForm, useVbenForm as useForm, z } from '@vben/common-ui';
import { $t } from '@vben/locales';

async function initSetupVbenForm() {
  setupVbenForm<ComponentType>({
    config: {
      // ant design vue组件库默认都是 v-model:value
      baseModelPropName: 'value',

      // 一些组件是 v-model:checked 或者 v-model:fileList
      modelPropNameMap: {
        Checkbox: 'checked',
        Radio: 'checked',
        Switch: 'checked',
        Upload: 'fileList',
      },
    },
    defineRules: {
      // 输入项目必填国际化适配
      required: (value, _params, ctx) => {
        if (value === undefined || value === null || value.length === 0) {
          return $t('ui.formRules.required', [ctx.label]);
        }
        return true;
      },
      // 选择项目必填国际化适配
      selectRequired: (value, _params, ctx) => {
        if (value === undefined || value === null) {
          return $t('ui.formRules.selectRequired', [ctx.label]);
        }
        return true;
      },
    },
  });
}

const useVbenForm = useForm<ComponentType, ComponentPropsMap>;

/**
 * 需要撑满整行的控件。
 * Input/Textarea 天然 100%，但 Select、日期、数字类控件默认是固定宽度，
 * 不统一撑满会导致同一弹窗内各字段右边缘参差不齐。
 */
const FULL_WIDTH_COMPONENTS = new Set([
  'ApiSelect',
  'AutoComplete',
  'Cascader',
  'DatePicker',
  'DateRangePicker',
  'Input',
  'InputNumber',
  'InputPassword',
  'Select',
  'Textarea',
  'TimePicker',
  'TimeRangePicker',
  'TreeSelect',
]);

function withFullWidth(schema: VbenFormSchema[] = []): VbenFormSchema[] {
  return schema.map((item) => {
    if (!FULL_WIDTH_COMPONENTS.has(item.component as string)) {
      return item;
    }
    const props = item.componentProps;
    return {
      ...item,
      componentProps:
        typeof props === 'function'
          ? (value: any, api: any) => ({
              style: 'width: 100%',
              ...props(value, api),
            })
          : { style: 'width: 100%', ...props },
    } as VbenFormSchema;
  });
}

/**
 * 管理端统一表单入口：所有新增/编辑表单共用同一套宽度规则
 * - label 宽度统一，保证各表单输入框起始位置一致
 * - 控件统一撑满，避免字段级漏写 style 造成宽度参差
 */
function useAdminForm(options: VbenFormProps) {
  return useVbenForm({
    ...options,
    schema: withFullWidth(options.schema),
    commonConfig: { labelWidth: 130, ...options.commonConfig },
  });
}

export { initSetupVbenForm, useAdminForm, useVbenForm, z };

export type VbenFormSchema = FormSchema<ComponentType, ComponentPropsMap>;
export type VbenFormProps = FormProps<ComponentType, ComponentPropsMap>;
