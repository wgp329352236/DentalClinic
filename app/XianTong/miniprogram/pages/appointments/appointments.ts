// pages/appointments/appointments.ts
import { getMyAppointments, cancelAppointment, checkinAppointment } from '../../utils/api'
import type { Appointment } from '../../types'

const WEEKDAY_NAMES = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

/**
 * 本地时区今天的日期（yyyy-MM-dd）。
 * 后端只允许就诊当天签到，按钮的显隐用它预判，最终以后端校验为准（防绕过/时区边界）。
 */
function getToday(): string {
  const now = new Date()
  const month = `${now.getMonth() + 1}`.padStart(2, '0')
  const day = `${now.getDate()}`.padStart(2, '0')
  return `${now.getFullYear()}-${month}-${day}`
}

function formatDateMeta(dateStr: string, todayStr: string) {
  const today = new Date(`${todayStr}T00:00:00`)
  const date = new Date(`${dateStr}T00:00:00`)
  const offset = Math.round((date.getTime() - today.getTime()) / 86400000)
  const weekText = offset === 0
    ? '今天'
    : offset === 1
      ? '明天'
      : WEEKDAY_NAMES[date.getDay()]
  return {
    dateMonth: `${date.getMonth() + 1}月`,
    dateDay: String(date.getDate()).padStart(2, '0'),
    dateWeek: weekText,
    dateLabel: `${date.getMonth() + 1}月${date.getDate()}日 ${WEEKDAY_NAMES[date.getDay()]}`
  }
}

const statusMap: Record<string, string> = {
  pending: '待确认',
  confirmed: '已确认',
  arrived: '已到店',
  completed: '已完成',
  cancelled: '已取消',
  no_show: '已爽约'
}

const statusClassMap: Record<string, string> = {
  pending: 'badge-warning',
  confirmed: 'badge-primary',
  arrived: 'badge-success',
  completed: 'badge-default',
  cancelled: 'badge-default',
  no_show: 'badge-danger'
}

interface AppointmentListItem extends Appointment {
  statusText: string
  statusClass: string
  dateMonth: string
  dateDay: string
  dateWeek: string
  dateLabel: string
  timeRange: string
  /** pending/confirmed 且就诊日期为今天：展示扫码签到按钮 */
  canCheckin: boolean
  /** 已提交、等待门店处理的取消申请 */
  hasPendingCancelRequest: boolean
  /** 取消申请结果提示；无申请或已通过时不展示 */
  cancelRequestText: string
  isUpcoming: boolean
}

type AppointmentTab = 'upcoming' | 'history'

Page({
  data: {
    appointments: [] as AppointmentListItem[],
    visibleAppointments: [] as AppointmentListItem[],
    loading: false,
    loadError: false,
    /** 扫码 + 签到请求进行中，防止重复调起/重复提交 */
    checkingIn: false,
    activeTab: 'upcoming' as AppointmentTab,
    upcomingCount: 0,
    historyCount: 0,
    listTitle: '即将到来的预约',
    listDescription: '请按预约时间提前到店'
  },

  onShow() {
    this.loadAppointments()
  },

  onPullDownRefresh() {
    this.loadAppointments().finally(() => {
      wx.stopPullDownRefresh()
    })
  },

  async loadAppointments() {
    this.setData({ loading: true, loadError: false })
    try {
      // GET /appointments/my，后端直接返回数组；兼容分页对象
      const result = await getMyAppointments()
      if (result.code !== 0) {
        throw new Error(result.message || '加载预约失败')
      }
      const rawList = Array.isArray(result.data)
        ? result.data
        : (result.data as any)?.list || []
      const today = getToday()
      const appointments: AppointmentListItem[] = rawList.map((appt: any) => {
        const appointmentDate: string = appt.appointmentDate || ''
        const status: string = appt.status
        const cancelRequestStatus: Appointment['cancelRequestStatus'] = appt.cancelRequestStatus || null
        const hasPendingCancelRequest = cancelRequestStatus === 'pending'
        const cancelRequestText = hasPendingCancelRequest
          ? '取消申请审核中，门店确认后预约将取消'
          : cancelRequestStatus === 'rejected'
            ? '取消申请未通过，预约仍然有效'
            : ''
        const dateMeta = formatDateMeta(appointmentDate, today)
        const isUpcoming = status === 'pending' || status === 'confirmed' || status === 'arrived'
        return {
          id: appt.id,
          clinicId: appt.clinicId || 0,
          clinicName: appt.clinicName || '',
          doctorId: appt.doctorId || 0,
          doctorName: appt.doctorName || '',
          departmentId: appt.departmentId || 0,
          departmentName: appt.departmentName || '',
          appointmentDate,
          startTime: appt.startTime || '',
          endTime: appt.endTime || null,
          appointmentTime: appt.appointmentTime || `${appointmentDate} ${appt.startTime || ''}`.trim(),
          status,
          remark: appt.remark,
          cancelRequestStatus,
          cancelRequestReason: appt.cancelRequestReason,
          cancelRequestedAt: appt.cancelRequestedAt,
          createdAt: appt.createdAt,
          ...dateMeta,
          timeRange: appt.endTime ? `${appt.startTime}-${appt.endTime}` : (appt.startTime || ''),
          // 只有「待确认/已确认 + 就诊当天」可扫码签到；arrived/completed 等状态后端会拒
          canCheckin:
            (status === 'pending' || status === 'confirmed') &&
            appointmentDate === today &&
            !hasPendingCancelRequest,
          hasPendingCancelRequest,
          cancelRequestText,
          statusText: statusMap[status] || status,
          statusClass: statusClassMap[status] || 'badge-default',
          isUpcoming
        }
      })

      const upcomingAppointments = appointments
        .filter(item => item.isUpcoming)
        .sort((left, right) =>
          `${left.appointmentDate} ${left.startTime}`.localeCompare(`${right.appointmentDate} ${right.startTime}`)
        )
      const historyAppointments = appointments
        .filter(item => !item.isUpcoming)
        .sort((left, right) =>
          `${right.appointmentDate} ${right.startTime}`.localeCompare(`${left.appointmentDate} ${left.startTime}`)
        )
      const activeTab = this.data.activeTab
      this.setData({
        appointments,
        upcomingCount: upcomingAppointments.length,
        historyCount: historyAppointments.length,
        visibleAppointments: activeTab === 'upcoming' ? upcomingAppointments : historyAppointments
      })
    } catch (error) {
      console.error('加载预约失败:', error)
      this.setData({ loadError: true })
      wx.showToast({ title: '加载预约失败，请稍后重试', icon: 'none' })
    } finally {
      this.setData({ loading: false })
    }
  },

  // 切换标签
  onTabChange(e: any) {
    const tab: AppointmentTab = e.currentTarget.dataset.tab === 'history' ? 'history' : 'upcoming'
    const visibleAppointments = this.data.appointments
      .filter(item => tab === 'upcoming' ? item.isUpcoming : !item.isUpcoming)
      .sort((left, right) => {
        const leftKey = `${left.appointmentDate} ${left.startTime}`
        const rightKey = `${right.appointmentDate} ${right.startTime}`
        return tab === 'upcoming' ? leftKey.localeCompare(rightKey) : rightKey.localeCompare(leftKey)
      })
    this.setData({
      activeTab: tab,
      visibleAppointments,
      listTitle: tab === 'upcoming' ? '即将到来的预约' : '历史预约',
      listDescription: tab === 'upcoming' ? '请按预约时间提前到店' : '已完成、已取消或爽约的记录'
    })
  },

  // 取消预约
  async onCancelAppointment(e: any) {
    const id = Number(e.currentTarget.dataset.id)
    wx.showModal({
      title: '提示',
      content: '确定要取消该预约吗？距就诊不足 2 小时时，将提交门店确认。',
      success: async (res) => {
        if (res.confirm) {
          try {
            const result = await cancelAppointment(id)
            const message = result.message || '操作成功'
            const waitingForReview = message.includes('取消申请已提交')
            if (waitingForReview) {
              wx.showModal({
                title: '取消申请已提交',
                content: message,
                showCancel: false
              })
            } else {
              wx.showToast({ title: message, icon: 'success' })
            }
            this.loadAppointments()
          } catch (error: any) {
            console.error('取消预约失败:', error)
            wx.showToast({ title: error?.message || '取消失败', icon: 'none' })
          }
        }
      }
    })
  },

  // 改约：预约页是 tabBar 页面，switchTab 不支持 query，使用全局态中转预约 ID
  onRescheduleAppointment(e: any) {
    const id = Number(e.currentTarget.dataset.id)
    if (!id) return
    const app = getApp<IAppOption>()
    app.setPendingRescheduleId(id)
    wx.switchTab({
      url: '/pages/appointment/appointment',
      fail: () => {
        app.setPendingRescheduleId(null)
        wx.showToast({ title: '打开改约页面失败', icon: 'none' })
      }
    })
  },

  goToAppointment() {
    wx.switchTab({ url: '/pages/appointment/appointment' })
  },

  retryLoad() {
    this.loadAppointments()
  },

  /**
   * 扫码到店签到（需求 3.2.2：pending/confirmed → arrived）。
   *
   * 流程：用户在门店扫前台「门店签到码」→ wx.scanCode 拿到码原文（后端签发的
   * HMAC 签名码 dc1.<clinicId>.<sig>）→ POST /appointments/{id}/checkin 原样上报，
   * 由后端验签并校验门店营业中且与预约门店一致，防止远程扫自制码签到；
   * 用户取消扫码不打扰，签到失败直接展示后端文案（如「扫码门店与预约门店不一致」）。
   */
  onScanCheckin(e: any) {
    if (this.data.checkingIn) return
    const id = Number(e.currentTarget.dataset.id)
    if (!id) return

    wx.scanCode({
      onlyFromCamera: false,
      scanType: ['qrCode'],
      success: async (scanRes: any) => {
        if (this.data.checkingIn) return

        // 码原文整体上报，由后端验签解析门店；空串/非本店码由后端拒绝
        const code = String(scanRes?.result || '').trim()
        if (!code) {
          wx.showToast({ title: '无效的门店码，请扫描门店前台二维码', icon: 'none' })
          return
        }

        this.setData({ checkingIn: true })
        wx.showLoading({ title: '签到中...', mask: true })
        try {
          await checkinAppointment(id, code)
          wx.showToast({ title: '签到成功', icon: 'success' })
          this.loadAppointments()
        } catch (error: any) {
          console.error('扫码签到失败:', error)
          wx.showToast({ title: error?.message || '签到失败', icon: 'none' })
        } finally {
          wx.hideLoading()
          this.setData({ checkingIn: false })
        }
      },
      fail: (err: any) => {
        // errMsg 为 "scanCode:fail cancel" 表示用户主动取消，无需提示
        if (!/cancel/i.test(err?.errMsg || '')) {
          wx.showToast({ title: '扫码失败，请重试', icon: 'none' })
        }
      }
    })
  }
})
