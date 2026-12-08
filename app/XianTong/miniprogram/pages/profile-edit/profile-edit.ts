// pages/profile-edit/profile-edit.ts
import {
  bindPhone,
  claimProfileCompleteReward,
  getUserProfile,
  updateUserProfile
} from '../../utils/api'
import type { UpdateProfileParams } from '../../utils/api'
import { checkLogin } from '../../utils/auth'

Page({
  data: {
    nickname: '',
    realName: '',
    phone: '',
    gender: null as number | null, // 1=男 2=女；未选择时不提交，避免误判资料已完善
    age: '' as number | string,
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

        // 服务端已绑定手机号才是积分校验依据；微信授权手机号只用于展示兜底
        const wechatPhone = app?.globalData?.wechatPhone || ''
        const phone = d.phone || wechatPhone

        // 昵称优先服务端值，其次微信登录昵称，最后才用手机号后 4 位兜底
        const wechatNickname = app?.globalData?.wechatNickname || ''
        const nickname = d.nickname || wechatNickname || this.defaultNickname(phone)

        this.setData({
          nickname,
          realName: d.realName || '',
          phone,
          gender: d.gender ?? null,
          age: d.age ?? '',
          avatar: app.getAvatarUrl(d.avatar || ''),
          canPickAvatar: !app.globalData.localAvatarPath
        })
      }
    } catch (error) {
      console.error('[ProfileEdit] 加载资料失败:', error)
      wx.showToast({ title: '加载失败', icon: 'none' })
    }
  },

  /** 昵称默认规则：手机号后 4 位；无手机号时回退微信用户名 */
  defaultNickname(phone: string): string {
    const trimmed = (phone || '').trim()
    if (/^1\d{10}$/.test(trimmed)) return trimmed.slice(-4)
    return ''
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
   * 成功后同步全局态 wechatPhone 与本页展示；失败/取消给出轻提示，不影响其他资料编辑。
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

  onNicknameInput(e: any) {
    this.setData({ nickname: e.detail.value })
  },

  onRealNameInput(e: any) {
    this.setData({ realName: e.detail.value })
  },

  onAgeInput(e: any) {
    this.setData({ age: e.detail.value })
  },

  onGenderChange(e: any) {
    this.setData({ gender: Number(e.detail.value) })
  },

  /**
   * 保存后回读校验（仅开发版/体验版执行）：
   * 比对本次提交的昵称是否真正落库；头像只存本地，不参与比对。
   */
  verifyProfileSaved(submitted: UpdateProfileParams, data: any) {
    if (submitted.nickname && data.nickname !== submitted.nickname) {
      console.error(
        `[ProfileEdit] 资料回读不一致：昵称 提交=${submitted.nickname} 服务端=${data.nickname ?? 'null'}`
      )
      return
    }
    console.log('[ProfileEdit] 资料回读一致：', { nickname: data.nickname })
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

    // 积分接口按姓名/手机号/性别/年龄 4 项判断资料是否完善，提前校验其中可手填的 3 项；
    // 手机号未授权也允许保存，只影响积分领取，不阻断资料落库
    if (!this.data.realName.trim()) {
      wx.showToast({ title: '请填写真实姓名', icon: 'none' })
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
        nickname: this.data.nickname.trim() || undefined,
        realName: this.data.realName.trim(),
        age: Number(age),
        gender: this.data.gender
      }

      // request.ts 已把 code !== 0 统一 reject，这里只需处理成功路径
      await updateUserProfile(payload)

      // 回读最新资料：既做开发校验，也用于判断能否领取积分
      const latestResult = await getUserProfile()
      const latest = latestResult.data
      if (!latest) throw new Error('保存成功，但无法回读资料，请稍后重试')

      if (wx.getAccountInfoSync().miniProgram.envVersion !== 'release') {
        this.verifyProfileSaved(payload, latest)
      }

      const missing = this.getMissingProfileFields(latest)
      if (missing.length > 0) {
        console.warn('[ProfileEdit] 资料仍不完整，跳过积分领取:', missing)
        // 必填项已在提交前校验，这里通常只剩未授权手机号
        const onlyPhone = missing.length === 1 && missing[0] === '手机号'
        wx.showToast({
          title: onlyPhone ? '资料已保存，授权手机号后可领积分' : `资料已保存，仍缺${missing.join('、')}`,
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
