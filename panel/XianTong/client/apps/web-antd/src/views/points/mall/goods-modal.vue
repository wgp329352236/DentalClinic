<script lang="ts" setup>
import type { UploadProps } from 'ant-design-vue';

import { computed, ref } from 'vue';

import { useVbenModal } from '@vben/common-ui';
import { IconifyIcon } from '@vben/icons';

import { Image, Input, message, Upload } from 'ant-design-vue';

import { useVbenForm } from '#/adapter/form';
import { createMallGoods, updateMallGoods } from '#/api/points';
import { uploadImage } from '#/api/upload';

const emit = defineEmits<{ success: [] }>();

const mode = ref<'create' | 'edit'>('create');
const editingId = ref<number>(0);
// 封面上传产出单个 URL，放在 schema 外避免提交前拆包
const coverImage = ref<string>('');
const uploading = ref<boolean>(false);
// 编辑限量商品时库存不能低于已兑数，用于表单提示与输入下限
const exchangedCount = ref<number>(0);

const title = computed(() =>
  mode.value === 'create' ? '新增商品' : '编辑商品',
);

// 预览加载失败时的灰色占位，避免出现浏览器裂图图标
const IMAGE_FALLBACK = `data:image/svg+xml;charset=utf-8,${encodeURIComponent(
  '<svg xmlns="http://www.w3.org/2000/svg" width="72" height="72"><rect width="72" height="72" fill="#f0f0f0"/></svg>',
)}`;

const customRequest: UploadProps['customRequest'] = async (options) => {
  const file = options.file as File;
  if (file.size / 1024 / 1024 > 5) {
    message.error('图片大小不能超过 5MB');
    options.onError?.(new Error('file too large'));
    return;
  }
  uploading.value = true;
  try {
    const result = await uploadImage(file);
    coverImage.value = result.url;
    message.success('上传成功');
    options.onSuccess?.(result);
  } catch (error: any) {
    if (!error?.response) message.error(error?.message || '上传失败');
    options.onError?.(error);
  } finally {
    uploading.value = false;
  }
};

const [Form, formApi] = useVbenForm({
  showDefaultActions: false,
  schema: [
    {
      component: 'Input',
      fieldName: 'name',
      label: '商品名称',
      rules: 'required',
      componentProps: {
        maxlength: 100,
        placeholder: '如：口腔检查 / 电动牙刷',
      },
    },
    {
      component: 'Select',
      fieldName: 'goodsType',
      label: '商品类型',
      defaultValue: 'service',
      help: '服务类到店使用，实物类到店领取',
      componentProps: {
        style: 'width: 100%',
        options: [
          { label: '服务', value: 'service' },
          { label: '实物', value: 'item' },
        ],
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'pointsPrice',
      label: '所需积分',
      rules: 'required',
      componentProps: {
        min: 1,
        precision: 0,
        style: 'width: 100%',
        placeholder: '兑换一次需要的积分',
      },
    },
    {
      component: 'InputNumber',
      fieldName: 'totalStock',
      label: '库存总量',
      defaultValue: -1,
      help: '填 -1 表示不限量；限量时不能小于已兑换数量',
      componentProps: { min: -1, precision: 0, style: 'width: 100%' },
    },
    {
      component: 'InputNumber',
      fieldName: 'sortOrder',
      label: '排序',
      defaultValue: 0,
      help: '数值越小在小程序中越靠前',
      componentProps: { min: 0, precision: 0, style: 'width: 100%' },
    },
    {
      component: 'Select',
      fieldName: 'status',
      label: '状态',
      defaultValue: 1,
      help: '下架后小程序商城不再展示该商品',
      componentProps: {
        style: 'width: 100%',
        options: [
          { label: '上架', value: 1 },
          { label: '下架', value: 0 },
        ],
      },
    },
    {
      component: 'Textarea',
      fieldName: 'description',
      label: '商品描述',
      componentProps: {
        rows: 3,
        maxlength: 500,
        showCount: true,
        placeholder: '兑换说明、适用门店等，最多 500 字',
      },
    },
  ],
});

const [Modal, modalApi] = useVbenModal({
  async onOpenChange(isOpen) {
    if (!isOpen) return;
    const data = modalApi.getData<{ mode: string; row?: any }>();
    mode.value = (data?.mode as any) || 'create';
    formApi.resetForm();

    if (mode.value === 'edit' && data?.row) {
      editingId.value = data.row.id;
      exchangedCount.value = data.row.exchangedCount ?? 0;
      coverImage.value = data.row.coverImage || '';
      formApi.setValues({
        name: data.row.name,
        goodsType: data.row.goodsType,
        pointsPrice: data.row.pointsPrice,
        totalStock: data.row.totalStock,
        sortOrder: data.row.sortOrder,
        status: data.row.status,
        description: data.row.description || '',
      });
    } else {
      editingId.value = 0;
      exchangedCount.value = 0;
      coverImage.value = '';
    }
  },
  async onConfirm() {
    const { valid } = await formApi.validate();
    if (!valid) return;

    const values = await formApi.getValues();
    const totalStock = Number(values.totalStock ?? -1);
    // 后端同样校验，这里先拦截减少一次往返
    if (totalStock !== -1 && totalStock < exchangedCount.value) {
      message.warning(`库存不能小于已兑换数量（${exchangedCount.value}）`);
      return;
    }

    const payload = {
      name: String(values.name).trim(),
      goodsType: values.goodsType || 'service',
      pointsPrice: Number(values.pointsPrice),
      totalStock,
      sortOrder: Number(values.sortOrder ?? 0),
      status: Number(values.status ?? 1),
      description: values.description?.trim() || null,
      coverImage: coverImage.value || null,
    };

    modalApi.setState({ confirmLoading: true });
    try {
      if (mode.value === 'create') {
        await createMallGoods(payload);
        message.success('创建成功');
      } else {
        await updateMallGoods(editingId.value, payload);
        message.success('更新成功');
      }
      emit('success');
      modalApi.close();
    } finally {
      modalApi.setState({ confirmLoading: false });
    }
  },
});
</script>

<template>
  <Modal :title="title">
    <div class="mb-4">
      <div class="mb-2">商品封面</div>
      <div class="flex items-center gap-4">
        <Upload
          :custom-request="customRequest"
          :show-upload-list="false"
          accept="image/jpeg,image/png,image/gif,image/webp"
          list-type="picture-card"
        >
          <div v-if="uploading">
            <IconifyIcon
              class="animate-spin"
              icon="ant-design:loading-outlined"
            />
            <div class="mt-1 text-xs">上传中</div>
          </div>
          <div v-else>
            <IconifyIcon icon="ant-design:plus-outlined" />
            <div class="mt-1 text-xs">上传封面</div>
          </div>
        </Upload>
        <Image
          v-if="coverImage"
          :fallback="IMAGE_FALLBACK"
          :height="72"
          :src="coverImage"
          :width="72"
          class="rounded object-cover"
        />
      </div>
      <!-- 可选：不上传时小程序用类型图标兜底，不阻塞商品创建 -->
      <div class="mt-2 flex items-center gap-2">
        <Input
          v-model:value="coverImage"
          allow-clear
          placeholder="或直接填写封面地址（选填），如 /api/v1/files/xxx.png"
        />
        <span class="text-muted-foreground shrink-0 text-xs">建议 1:1</span>
      </div>
    </div>
    <Form />
  </Modal>
</template>

<style scoped>
/* Ant 开启 showCount 后会把 textarea 包进内联 span 并丢弃传入的 style，导致输入框只占半行，这里强制撑满 */
:deep(.ant-input-textarea-show-count) {
  display: block;
  width: 100%;
}
</style>
