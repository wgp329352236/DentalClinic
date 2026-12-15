// pages/profile-edit/profile-edit.ts
import {
  bindPhone,
  claimProfileCompleteReward,
  getUserProfile,
  updateUserProfile
} from '../../utils/api'
import type { UpdateProfileParams } from '../../utils/api'
import { checkLogin } from '../../utils/auth'

function todayString(): string {
  const date = new Date()
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

Page({
  data: {
    realName: '',
    phone: '',
    gender: null as number | null, // 1=男 2=女；未选择时不提交，避免误判资料已完善
    age: '' as number | string,
    birthDate: '',
    maxBirthDate: todayString(),
    // 头像只存本地：本地头像 > 微信登录头像 > 服务端历史头像 > 默认图
    avatar: '',
    // 未设置过本地头像时展示「选择头像」入口；设置后锁定只读
    canPickAvatar: false,
    submitting: false
  },

  async onLoad() {
    if (!checkLogin()) return
    await this.loadProfile()
  },

  async loadProfile() {
    try {
      const result = await getUserProfile()
      if (result.code === 0 && result.data) {
        const d = result.data
        const app = getApp<IAppOption>()

        // 服务端已保存手机号优先；未保存时可用微信授权手机号作首次填写兜底
        const wechatPhone = app?.globalData?.wechatPhone || ''
        const phone = d.phone || wechatPhone

        this.setData({
          realName: d.realName || '',
          phone,
          gender: d.gender ?? null,
          age: d.age ?? '',
          birthDate: d.birthDate || '',
          avatar: app.getAvatarUrl(d.avatar || ''),
          canPickAvatar: !app.globalData.localAvatarPath
        })
      }
    } catch (error) {
      console.error('[ProfileEdit] 加载资料失败:', error)
      wx.showToast({ title: '加载失败', icon: 'none' })
    }
  },

  /**
   * 微信「头像选择能力」：仅在未设置过本地头像时可用。
   *
   * 选中的临时文件保存到小程序本地文件系统，路径写入本地缓存，**不上传服务器**；
   * 设置后头像行变为只读，不允许再次修改。
   */
  async onChooseAvatar(e: any) {
    const app = getApp<IAppOption>()
    if (app.globalData.localAvatarPath) return
    const tempPath = e?.detail?.avatarUrl
    if (!tempPath) return

    try {
      const savedPath = await this.saveAvatarToLocal(tempPath)
      app.setLocalAvatarPath(savedPath)
      // 同步全局用户信息，首页/我的页返回时立即显示新头像
      const current = app.globalData.userInfo
      if (current) app.setUserInfo({ ...current, avatar: savedPath })
      this.setData({ avatar: savedPath, canPickAvatar: false })
      wx.showToast({ title: '头像已设置', icon: 'success' })
    } catch (error: any) {
      // 用户在选图面板点取消也会走到这里，不弹错误提示
      if (error?.errMsg?.includes('cancel')) return
      console.error('[ProfileEdit] 头像保存失败:', error)
      wx.showToast({ title: '头像设置失败，请重试', icon: 'none' })
    }
  },

  /** 把 chooseAvatar 返回的临时文件持久化到小程序本地目录（不经过服务器） */
  saveAvatarToLocal(tempPath: string): Promise<string> {
    return new Promise((resolve, reject) => {
      const filePath = `${wx.env.USER_DATA_PATH}/avatar_${Date.now()}.jpg`
      wx.getFileSystemManager().saveFile({
        tempFilePath: tempPath,
        filePath,
        success: (res: any) => resolve(res.savedFilePath || filePath),
        fail: reject
      })
    })
  },

  /**
   * 手机号授权：open-type="getPhoneNumber" 回调，把 code 交后端换取并落库。
   * 成功后同步全局态 wechatPhone 与本页展示；用户仍可在输入框中改成实际使用号码。
   * 失败/取消给出轻提示，不影响其他资料编辑。
   *
   * 号码命中「门店建档」档案时，后端会把该档案接管成本微信身份、删除当前空号并回带新 token：
   * 此时必须先替换本地 token 再拉资料，否则后续请求仍带着已删除账号的凭证。
   */
  async onReauthorizePhone(e: any) {
    if (e?.detail?.errMsg !== 'getPhoneNumber:ok' || !e?.detail?.code) {
      console.warn('[ProfileEdit] 手机号授权未完成:', e?.detail?.errMsg)
      return
    }
    try {
      const result = await bindPhone(e.detail.code)
      const data = result.data
      const phone = data?.phone || ''
      if (!phone) return
      const app = getApp<IAppOption>()
      if (data?.accessToken) {
        app.setToken(data.accessToken)
        if (data.refreshToken) wx.setStorageSync('refreshToken', data.refreshToken)
        await this.loadProfile()
      }
      app?.setWechatPhone(phone)
      this.setData({ phone })
      wx.showToast({ title: '手机号已更新', icon: 'success' })
    } catch (error: any) {
      console.error('[ProfileEdit] 手机号授权失败:', error)
      wx.showToast({ title: error?.message || '授权失败，请重试', icon: 'none' })
    }
  },

  onRealNameInput(e: any) {
    this.setData({ realName: e.detail.value })
  },

  /** 手机号支持手工填写；输入时只保留数字，避免空格或符号导致保存失败。 */
  onPhoneInput(e: any) {
    const phone = String(e.detail.value || '').replace(/\D/g, '').slice(0, 11)
    this.setData({ phone })
  },

  onAgeInput(e: any) {
    this.setData({ age: e.detail.value })
  },

  onBirthDateChange(e: any) {
    this.setData({ birthDate: e.detail.value || '' })
  },

  onGenderChange(e: any) {
    this.setData({ gender: Number(e.detail.value) })
  },

  /**
   * 保存后回读校验（仅开发版/体验版执行）：
   * 比对本次提交的真实姓名和手机号是否真正落库；头像只存本地，不参与比对。
   * 日志不输出真实姓名和手机号原文，避免敏感信息进入客户端日志。
   */
  verifyProfileSaved(submitted: UpdateProfileParams, data: any) {
    const checks: Array<{ label: string; submitted?: string; saved?: string | null }> = [
      { label: '真实姓名', submitted: submitted.realName, saved: data.realName },
      { label: '手机号', submitted: submitted.phone, saved: data.phone }
    ]
    const mismatched = checks
      .filter(item => item.submitted && item.submitted !== item.saved)
      .map(item => item.label)
    if (mismatched.length > 0) {
      console.error(`[ProfileEdit] 资料回读不一致：${mismatched.join('、')}`)
      return
    }
    console.log('[ProfileEdit] 资料回读一致')
  },

  /** 按积分接口口径列出仍未完善的字段，避免只收到笼统的 400 提示。 */
  getMissingProfileFields(profile: any): string[] {
    const missing: string[] = []
    if (!profile?.realName?.trim()) missing.push('真实姓名')
    if (!profile?.phone?.trim()) missing.push('手机号')
    if (profile?.gender == null) missing.push('性别')
    if (profile?.age == null) missing.push('年龄')
    return missing
  },

  // 提交保存
  async onSave() {
    if (this.data.submitting) return

    // 积分接口按姓名/手机号/性别/年龄 4 项判断资料是否完善，本页要求这 4 项全部填写。
    if (!this.data.realName.trim()) {
      wx.showToast({ title: '请填写真实姓名', icon: 'none' })
      return
    }
    const phone = this.data.phone.trim()
    if (!phone) {
      wx.showToast({ title: '请填写手机号', icon: 'none' })
      return
    }
    if (!/^1[3-9]\d{9}$/.test(phone)) {
      wx.showToast({ title: '请填写正确的手机号', icon: 'none' })
      return
    }
    if (this.data.gender === null) {
      wx.showToast({ title: '请选择性别', icon: 'none' })
      return
    }
    if (this.data.age === '') {
      wx.showToast({ title: '请填写年龄', icon: 'none' })
      return
    }

    const age = this.data.age
    if (Number(age) < 0 || Number(age) > 150) {
      wx.showToast({ title: '年龄需在 0-150 之间', icon: 'none' })
      return
    }

    this.setData({ submitting: true })
    try {
      // 头像只存本地，提交时不再携带 avatar
      const payload: UpdateProfileParams = {
        realName: this.data.realName.trim(),
        // 手机号是完整可编辑字段，空值也应提交，确保用户清空后不会继续保留服务端旧号码
        phone,
        age: Number(age),
        gender: this.data.gender,
        birthDate: this.data.birthDate || undefined
      }

      // request.ts 已把 code !== 0 统一 reject，这里只需处理成功路径
      await updateUserProfile(payload)

      // 回读最新资料：既做开发校验，也用于判断能否领取积分
      const latestResult = await getUserProfile()
      const latest = latestResult.data
      if (!latest) throw new Error('保存成功，但无法回读资料，请稍后重试')

      // 同步本地身份缓存，返回「我的」页时先展示最新真实姓名和手机号，随后 onShow 再校准。
      const app = getApp<IAppOption>()
      const current = app.globalData.userInfo
      if (current) {
        app.setUserInfo({
          ...current,
          name: latest.realName || '',
          nickname: latest.nickname || '',
          phone: latest.phone || ''
        })
      }

      if (wx.getAccountInfoSync().miniProgram.envVersion !== 'release') {
        this.verifyProfileSaved(payload, latest)
      }

      const missing = this.getMissingProfileFields(latest)
      if (missing.length > 0) {
        console.warn('[ProfileEdit] 资料仍不完整，跳过积分领取:', missing)
        wx.showToast({
          title: `资料已保存，仍缺${missing.join('、')}`,
          icon: 'none',
          duration: 2500
        })
        setTimeout(() => wx.navigateBack(), 2500)
        return
      }

      // 资料保存已成功；积分领取失败（网络异常等）不能回滚或阻断保存结果。
      let pointsEarned = 0
      try {
        const reward = await claimProfileCompleteReward()
        pointsEarned = Number(reward.data?.pointsEarned || 0)
      } catch (rewardError) {
        console.warn('[ProfileEdit] 完善资料积分领取失败:', rewardError)
      }

      wx.showToast({
        title: pointsEarned > 0 ? `资料已保存，积分+${pointsEarned}` : '保存成功',
        icon: pointsEarned > 0 ? 'none' : 'success',
        duration: pointsEarned > 0 ? 2200 : 1200
      })
      setTimeout(() => wx.navigateBack(), pointsEarned > 0 ? 2200 : 1200)
    } catch (error: any) {
      // 唯一约束冲突（409）等已由 request.ts reject 成带后端文案的 Error，直接展示即可
      wx.showToast({ title: error?.message || '保存失败，请稍后重试', icon: 'none' })
    } finally {
      this.setData({ submitting: false })
    }
  }
})
