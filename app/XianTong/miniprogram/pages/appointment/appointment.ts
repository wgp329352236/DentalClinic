// pages/appointment/appointment.ts
import {
  createAppointment,
  getClinics,
  getDepartments,
  getDoctorSlots,
  getDoctors,
  getMyAppointments,
  rescheduleAppointment
} from '../../utils/api'
import {
  getCachedLocation,
  getCurrentLocation,
  mapClinicForDisplay,
  requestSubscribeMessage,
  resolveFileUrl,
  sortClinicsByDistance
} from '../../utils/util'
import type { UserLocation } from '../../utils/util'
import type { Clinic, Department, Doctor, TimeSlot } from '../../types'

interface SelectableSlot extends TimeSlot {
  id: string
  timeRange: string
  dateLabel: string
  remaining: number
  remainingText: string
}

interface CalendarDate {
  date: string
  weekText: string
  dayText: string
  monthText: string
  dateLabel: string
  availableCount: number
  availableText: string
  ariaText: string
  hasAvailable: boolean
}

interface TimePeriodGroup {
  key: string
  name: string
  icon: string
  slots: SelectableSlot[]
  fullCount: number
}

/** 使用本地时区格式化日期，避免 toISOString() 在 UTC+8 把凌晨日期减一天。 */
function formatLocalDate(date: Date): string {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  return `${year}-${month}-${day}`
}

const WEEKDAY_NAMES = ['周日', '周一', '周二', '周三', '周四', '周五', '周六']

/** 生成日期卡片的展示字段，统一使用本地日期，避免跨时区时“今天”错位。 */
function getCalendarDateMeta(dateStr: string, todayStr: string): CalendarDate {
  const date = new Date(`${dateStr}T00:00:00`)
  const today = new Date(`${todayStr}T00:00:00`)
  const dayOffset = Math.round((date.getTime() - today.getTime()) / 86400000)
  const weekText = dayOffset === 0 ? '今天' : dayOffset === 1 ? '明天' : WEEKDAY_NAMES[date.getDay()]
  return {
    date: dateStr,
    weekText,
    dayText: String(date.getDate()),
    monthText: `${date.getMonth() + 1}月`,
    dateLabel: `${date.getMonth() + 1}月${date.getDate()}日 ${WEEKDAY_NAMES[date.getDay()]}`,
    availableCount: 0,
    availableText: '已约满',
    ariaText: '已约满',
    hasAvailable: false
  }
}

function getPeriodKey(startTime: string): string {
  const hour = Number(startTime.split(':')[0] || 0)
  if (hour < 12) return 'morning'
  if (hour < 18) return 'afternoon'
  return 'evening'
}

const PERIOD_META: Record<string, { name: string; icon: string }> = {
  morning: { name: '上午', icon: '☀️' },
  afternoon: { name: '下午', icon: '🌤️' },
  evening: { name: '晚间', icon: '🌙' }
}

Page({
  data: {
    clinics: [] as Clinic[],
    departments: [] as Department[],
    doctors: [] as Doctor[],
    timeSlots: [] as SelectableSlot[],
    calendarDates: [] as CalendarDate[],
    currentSlots: [] as SelectableSlot[],
    periodGroups: [] as TimePeriodGroup[],
    selectedDate: '',
    selectedDateTitle: '',
    selectedDateAvailableCount: 0,
    availableDateCount: 0,

    // 当前选择
    selectedClinicId: null as number | null,
    selectedDepartmentId: null as number | null,
    selectedDoctorId: null as number | null,
    selectedSlot: null as SelectableSlot | null,

    // 步骤：1-选门诊 2-选科室 3-选医生 4-选时段 5-确认
    step: 1,
    stepTitle: '选择门诊',
    stepHint: '选择就近门诊，开启您的就诊安排',

    // 顶部步骤条：页面跳转后保留完整流程上下文
    stepItems: [
      { value: 1, label: '门诊', showLine: true },
      { value: 2, label: '科室', showLine: true },
      { value: 3, label: '医生', showLine: true },
      { value: 4, label: '时间', showLine: true },
      { value: 5, label: '确认', showLine: false }
    ],

    loading: false,
    departmentsLoading: false,
    doctorsLoading: false,

    // 改约模式：沿用原预约的门店/科室/医生，只允许重新选择日期和时段
    rescheduleAppointmentId: null as number | null,
    isReschedule: false,
    originalAppointmentText: '',

    // 用于 WXML 显示的选中项信息
    selectedClinicName: '',
    selectedClinicAddress: '',
    selectedClinicPhone: '',
    selectedDepartmentName: '',
    selectedDoctorName: '',
    selectedDoctorAvatar: '',
    selectedDoctorTitle: '',
    selectedDoctorSpecialty: '',
    selectedDoctorInitial: ''
  },

  onLoad(options: any) {
    if (options.clinicId) {
      this.setData({ selectedClinicId: Number(options.clinicId) })
    }
    this.loadClinics()
    // 后端 /departments 要求 clinicId 必填，仅在有选中门诊时加载
    if (this.data.selectedClinicId) {
      this.loadDepartments()
    }
  },

  getStepMeta(step: number, isReschedule: boolean): { title: string; hint: string } {
    if (isReschedule && step === 4) {
      return {
        title: '选择新时段',
        hint: '门店、科室与医生保持不变，请选择新的就诊时间'
      }
    }
    const titles: Record<number, string> = {
      1: '选择门诊',
      2: '选择科室',
      3: '选择医生',
      4: '选择时段',
      5: isReschedule ? '确认改约' : '确认预约'
    }
    const hints: Record<number, string> = {
      1: '选择就近门诊，开启您的就诊安排',
      2: '请选择本次需要就诊的科室',
      3: '选择适合您的医生，查看擅长方向',
      4: '选择日期与具体时段，确认医生排班',
      5: '核对预约信息后提交，结果以门店确认为准'
    }
    return { title: titles[step] || '', hint: hints[step] || '' }
  },

  /**
   * 消费首页中转过来的门诊 id。
   *
   * 本页是 tabBar 页面，首页只能用 switchTab 跳转而它不支持 query，
   * 因此门诊 id 走 app.globalData.pendingClinicId 中转。读到后立即置空，
   * 否则用户下次自己点 tabBar 进来还会被强行切回上次那家门诊。
   */
  onShow() {
    const app = getApp<IAppOption>()
    const pendingRescheduleId = app?.globalData?.pendingRescheduleId
    if (pendingRescheduleId) {
      app.setPendingRescheduleId(null)
      // 改约入口优先于首页门店入口，避免同时残留两个中转值时误切到新预约流程。
      app.setPendingClinicId(null)
      this.loadRescheduleAppointment(pendingRescheduleId)
      return
    }

    const pending = app?.globalData?.pendingClinicId
    if (!pending) return
    app.setPendingClinicId(null)
    // onLoad 可能已经跑完（页面被缓存），这里要重新拉一次该门诊下的科室
    this.setData({ selectedClinicId: pending })
    this.loadDepartments(pending)
    this.loadDoctors(pending)
  },

  /** 从预约记录页进入改约：读取原预约并直接进入选时段步骤。 */
  async loadRescheduleAppointment(appointmentId: number) {
    this.setData({ loading: true })
    wx.showLoading({ title: '加载预约中...', mask: true })
    try {
      const result = await getMyAppointments(undefined, 1, 100)
      const list = Array.isArray(result.data)
        ? result.data
        : ((result.data as any)?.list || [])
      const appointment = list.find((item: any) => Number(item.id) === appointmentId)

      if (!appointment) throw new Error('预约不存在或已失效')
      if (appointment.status !== 'pending' && appointment.status !== 'confirmed') {
        throw new Error('当前预约状态不支持改约')
      }
      if (appointment.cancelRequestStatus === 'pending') {
        throw new Error('取消申请审核中，暂不能改约')
      }

      const endText = appointment.endTime ? `-${appointment.endTime}` : ''
      const clinic = this.data.clinics.find(item => item.id === appointment.clinicId)
      const stepMeta = this.getStepMeta(4, true)
      this.setData({
        rescheduleAppointmentId: appointmentId,
        isReschedule: true,
        selectedClinicId: appointment.clinicId,
        selectedClinicName: appointment.clinicName || '',
        selectedClinicAddress: clinic?.address || '',
        selectedClinicPhone: clinic?.phone || '',
        selectedDepartmentId: appointment.departmentId || null,
        selectedDepartmentName: appointment.departmentName || '',
        selectedDoctorId: appointment.doctorId,
        selectedDoctorName: appointment.doctorName || '',
        selectedDoctorAvatar: '',
        selectedDoctorTitle: '',
        selectedDoctorSpecialty: '',
        selectedDoctorInitial: String(appointment.doctorName || '').charAt(0),
        selectedSlot: null,
        originalAppointmentText:
          `${appointment.appointmentDate || ''} ${appointment.startTime || ''}${endText}`.trim(),
        step: 4,
        stepTitle: stepMeta.title,
        stepHint: stepMeta.hint
      })
      await this.loadTimeSlots(appointment.doctorId)
    } catch (error: any) {
      console.error('加载改约预约失败:', error)
      wx.showToast({ title: error?.message || '加载改约信息失败', icon: 'none' })
    } finally {
      wx.hideLoading()
      this.setData({ loading: false })
    }
  },

  // 加载门店列表
  async loadClinics() {
    try {
      const result = await getClinics()
      if (result.code !== 0 || !result.data) return
      const rawList = result.data

      // 有有效定位缓存时首帧直接按距离渲染，避免先默认顺序再重排的二次刷新
      const cachedLocation = getCachedLocation()
      if (cachedLocation) {
        this.applyClinics(rawList, cachedLocation)
        return
      }

      // 无缓存时先用服务端数据渲染，定位成功后再补距离；内容无变化不重复 setData
      this.applyClinics(rawList, null)
      const location = await getCurrentLocation()
      if (location) this.applyClinics(rawList, location)
    } catch (error) {
      console.error('加载门店失败:', error)
      wx.showToast({ title: '加载门店失败', icon: 'none' })
    }
  },

  /** 映射并渲染门店列表；列表顺序与展示字段无变化时跳过 setData。 */
  applyClinics(rawList: any[], location: UserLocation | null) {
    const clinics = sortClinicsByDistance(
      rawList.map((item: any) => mapClinicForDisplay(item, location))
    )
    if (this.isSameClinics(clinics)) return

    this.setData({ clinics })
    const selectedClinic = clinics.find(clinic => clinic.id === this.data.selectedClinicId)
    if (selectedClinic) {
      this.setData({
        selectedClinicName: selectedClinic.name,
        selectedClinicAddress: selectedClinic.address,
        selectedClinicPhone: selectedClinic.phone
      })
    }
  },

  /** 对比新列表与当前列表的顺序、距离和营业状态是否一致。 */
  isSameClinics(next: Clinic[]): boolean {
    const current = this.data.clinics
    if (current.length !== next.length) return false
    return next.every((clinic, index) => {
      const prev = current[index]
      return (
        prev.id === clinic.id &&
        prev.distanceText === clinic.distanceText &&
        prev.openStatusText === clinic.openStatusText &&
        prev.businessDayText === clinic.businessDayText &&
        prev.businessHours === clinic.businessHours
      )
    })
  },

  // 加载科室列表
  async loadDepartments(clinicId?: number | null) {
    const targetClinicId = clinicId ?? this.data.selectedClinicId
    if (!targetClinicId) {
      this.setData({ departments: [], doctors: [], departmentsLoading: false })
      return
    }
    this.setData({ departments: [], departmentsLoading: true })
    try {
      const result = await getDepartments(targetClinicId)
      if (result.code === 0 && result.data) {
        this.setData({ departments: result.data })
      }
    } catch (error) {
      console.error('加载科室失败:', error)
      wx.showToast({ title: '加载科室失败', icon: 'none' })
    } finally {
      this.setData({ departmentsLoading: false })
    }
  },

  // 加载医生列表
  async loadDoctors(clinicId?: number | null, departmentId?: number | null) {
    const targetClinicId = clinicId ?? this.data.selectedClinicId
    const targetDepartmentId = departmentId ?? this.data.selectedDepartmentId
    if (!targetClinicId) {
      this.setData({ doctors: [], doctorsLoading: false })
      return
    }
    this.setData({ doctors: [], doctorsLoading: true })
    try {
      const result = await getDoctors(targetClinicId, targetDepartmentId || undefined)
      if (result.code === 0 && result.data) {
        // 后端 specialties 可能是逗号分隔字符串，部分 Mock 数据则是数组；
        // 这里统一成可读文本，WXML 不依赖具体返回形态。
        const doctors = result.data.map((doctor: any) => {
          const specialties = Array.isArray(doctor.specialties)
            ? doctor.specialties.join(' · ')
            : String(doctor.specialties || '').split(/[,，、]/).filter(Boolean).join(' · ')
          return {
            ...doctor,
            avatar: resolveFileUrl(doctor.avatar || ''),
            specialtyText: specialties,
            initial: String(doctor.name || '').charAt(0)
          }
        })
        this.setData({ doctors })
      }
    } catch (error) {
      console.error('加载医生失败:', error)
      wx.showToast({ title: '加载医生失败', icon: 'none' })
    } finally {
      this.setData({ doctorsLoading: false })
    }
  },

  // 加载医生时段
  async loadTimeSlots(doctorId: number) {
    try {
      const today = new Date()
      const dates = Array.from({ length: 7 }, (_, index) => {
        const date = new Date(today)
        date.setDate(today.getDate() + index)
        return formatLocalDate(date)
      })
      this.setData({
        timeSlots: [],
        calendarDates: [],
        currentSlots: [],
        periodGroups: [],
        selectedDate: '',
        selectedDateTitle: '',
        selectedDateAvailableCount: 0,
        availableDateCount: 0
      })

      // 7 天时段并行请求，避免按日期串行等待；单日失败不影响其他日期展示。
      const results = await Promise.all(dates.map(async dateStr => {
        try {
          const result = await getDoctorSlots(
            doctorId,
            dateStr,
            this.data.selectedClinicId || undefined
          )
          return result.code === 0 && Array.isArray(result.data) ? result.data : []
        } catch (error) {
          console.warn(`[Appointment] 加载 ${dateStr} 时段失败:`, error)
          return []
        }
      }))

      const todayStr = formatLocalDate(today)
      const slots: SelectableSlot[] = dates.flatMap((dateStr, dateIndex) =>
        (results[dateIndex] || []).map((slot: any) => {
          const remaining = Math.max(0, Number(slot.remaining ?? slot.maxAppointments ?? 0))
          const dateMeta = getCalendarDateMeta(dateStr, todayStr)
          return {
            id: `${dateStr}-${slot.startTime}`,
            date: dateStr,
            startTime: slot.startTime,
            endTime: slot.endTime,
            available: slot.available === true || remaining > 0,
            timeRange: `${slot.startTime}-${slot.endTime}`,
            dateLabel: dateMeta.dateLabel,
            remaining,
            remainingText: remaining > 1 ? `剩 ${remaining} 个` : remaining === 1 ? '仅剩 1 个' : '已约满'
          }
        })
      ).sort((left, right) => {
        const dateOrder = left.date.localeCompare(right.date)
        return dateOrder || left.startTime.localeCompare(right.startTime)
      })

      this.setData({ timeSlots: slots })
      this.setupCalendarDates(slots)
    } catch (error) {
      console.error('加载时段失败:', error)
      wx.showToast({ title: '加载时段失败', icon: 'none' })
    }
  },

  /** 将时段汇总为日期横滑卡片，并默认选中最近一个还有号的日期。 */
  setupCalendarDates(slots: SelectableSlot[]) {
    const today = new Date()
    const todayStr = formatLocalDate(today)
    const dates = Array.from({ length: 7 }, (_, index) => {
      const date = new Date(today)
      date.setDate(today.getDate() + index)
      return formatLocalDate(date)
    })
    const calendarDates = dates.map(dateStr => {
      const meta = getCalendarDateMeta(dateStr, todayStr)
      const availableCount = slots.filter(slot => slot.date === dateStr && slot.available).length
      return {
        ...meta,
        availableCount,
        availableText: availableCount > 0 ? `${availableCount}个` : '无号',
        ariaText: availableCount > 0 ? `${availableCount} 个可约` : '已约满',
        hasAvailable: availableCount > 0
      }
    })
    const preferredDate = calendarDates.find(item => item.hasAvailable) || calendarDates[0]
    this.setData({
      calendarDates,
      availableDateCount: calendarDates.filter(item => item.hasAvailable).length
    })
    if (preferredDate) {
      this.applySelectedDate(preferredDate.date)
    }
  },

  /** 切换日期后只展示当天的时段，并按上午/下午/晚间分组。 */
  applySelectedDate(dateStr: string) {
    const dateOption = this.data.calendarDates.find(item => item.date === dateStr)
    const currentSlots = this.data.timeSlots.filter(slot => slot.date === dateStr)
    const keys = ['morning', 'afternoon', 'evening']
    const periodGroups = keys
      .map(key => {
        const periodSlots = currentSlots.filter(slot => getPeriodKey(slot.startTime) === key)
        return {
          key,
          ...PERIOD_META[key],
          slots: periodSlots.filter(slot => slot.available),
          fullCount: periodSlots.filter(slot => !slot.available).length
        }
      })
      .filter(group => group.slots.length > 0 || group.fullCount > 0)

    this.setData({
      selectedDate: dateStr,
      selectedDateTitle: dateOption?.dateLabel || dateStr,
      selectedDateAvailableCount: dateOption?.availableCount || 0,
      currentSlots,
      periodGroups
    })
  },

  // 选择门诊
  onSelectClinic(e: any) {
    const clinicId = Number(e.currentTarget.dataset.id)
    const clinic = this.data.clinics.find(c => c.id === clinicId)
    const stepMeta = this.getStepMeta(2, false)
    this.setData({
      selectedClinicId: clinicId,
      selectedClinicName: clinic?.name || '',
      selectedClinicAddress: clinic?.address || '',
      selectedClinicPhone: clinic?.phone || '',
      selectedDepartmentId: null,
      selectedDepartmentName: '',
      selectedDoctorId: null,
      selectedDoctorName: '',
      selectedDoctorAvatar: '',
      selectedDoctorTitle: '',
      selectedDoctorSpecialty: '',
      selectedDoctorInitial: '',
      selectedSlot: null,
      departments: [],
      doctors: [],
      timeSlots: [],
      calendarDates: [],
      currentSlots: [],
      periodGroups: [],
      selectedDate: '',
      selectedDateTitle: '',
      selectedDateAvailableCount: 0,
      availableDateCount: 0,
      step: 2,
      stepTitle: stepMeta.title,
      stepHint: stepMeta.hint
    })
    this.loadDepartments(clinicId)
  },

  // 选择科室
  onSelectDepartment(e: any) {
    const departmentId = Number(e.currentTarget.dataset.id)
    const department = this.data.departments.find(d => d.id === departmentId)
    const stepMeta = this.getStepMeta(3, false)
    this.setData({
      selectedDepartmentId: departmentId,
      selectedDepartmentName: department?.name || '',
      selectedDoctorId: null,
      selectedDoctorName: '',
      selectedDoctorAvatar: '',
      selectedDoctorTitle: '',
      selectedDoctorSpecialty: '',
      selectedDoctorInitial: '',
      selectedSlot: null,
      doctors: [],
      timeSlots: [],
      step: 3,
      stepTitle: stepMeta.title,
      stepHint: stepMeta.hint
    })
    this.loadDoctors(this.data.selectedClinicId, departmentId)
  },

  // 选择医生
  async onSelectDoctor(e: any) {
    const doctorId = Number(e.currentTarget.dataset.id)
    const doctor = this.data.doctors.find(d => d.id === doctorId) as any
    const stepMeta = this.getStepMeta(4, false)
    this.setData({
      selectedDoctorId: doctorId,
      selectedDoctorName: doctor?.name || '',
      selectedDoctorAvatar: doctor?.avatar || '',
      selectedDoctorTitle: doctor?.title || '',
      selectedDoctorSpecialty: doctor?.specialtyText || '',
      selectedDoctorInitial: String(doctor?.name || '').charAt(0),
      selectedSlot: null,
      step: 4,
      stepTitle: stepMeta.title,
      stepHint: stepMeta.hint,
      loading: true
    })
    await this.loadTimeSlots(doctorId)
    this.setData({ loading: false })
  },

  onSelectDate(e: any) {
    const date = String(e.currentTarget.dataset.date || '')
    if (!date || date === this.data.selectedDate) return
    this.applySelectedDate(date)
  },

  // 选择时段
  onSelectSlot(e: any) {
    const slotId = String(e.currentTarget.dataset.id || '')
    const slot = this.data.timeSlots.find(item => item.id === slotId)
    if (!slot?.available) return
    // 微信单次最多申请 3 个模板：选时段时先申请两次就诊提醒，
    // 提交页再把剩余两个名额留给“已提交”和“已确认”。
    requestSubscribeMessage([
      'appointment_remind_evening',
      'appointment_remind_morning'
    ])
    const stepMeta = this.getStepMeta(5, this.data.isReschedule)
    this.setData({
      selectedSlot: slot,
      step: 5,
      stepTitle: stepMeta.title,
      stepHint: stepMeta.hint
    })
  },

  // 提交预约
  async submitAppointment() {
    // 订阅消息授权引导：必须在点击事件的同步链上调用，不能放到 await 之后
    requestSubscribeMessage([
      'appointment_submitted',
      'appointment_confirmed'
    ])

    const {
      selectedClinicId,
      selectedDoctorId,
      selectedDepartmentId,
      selectedSlot,
      rescheduleAppointmentId
    } = this.data

    if (!selectedClinicId || !selectedDoctorId || !selectedDepartmentId || !selectedSlot) {
      wx.showToast({ title: '请完整选择预约信息', icon: 'none' })
      return
    }

    this.setData({ loading: true })

    try {
      const result = rescheduleAppointmentId
        ? await rescheduleAppointment(rescheduleAppointmentId, {
            appointmentDate: selectedSlot.date,
            startTime: selectedSlot.startTime
          })
        : await createAppointment({
            clinicId: selectedClinicId,
            doctorId: selectedDoctorId,
            departmentId: selectedDepartmentId,
            appointmentDate: selectedSlot.date,
            startTime: selectedSlot.startTime
          })

      if (result.code === 0) {
        wx.showToast({ title: result.message || (rescheduleAppointmentId ? '改约成功' : '预约成功'), icon: 'success' })
        // tabBar 页面会被复用：提交成功后清理改约上下文和选择，避免下次进入仍停留在确认页。
        const stepMeta = this.getStepMeta(1, false)
        this.setData({
          step: 1,
          stepTitle: stepMeta.title,
          stepHint: stepMeta.hint,
          rescheduleAppointmentId: null,
          isReschedule: false,
          originalAppointmentText: '',
          selectedClinicId: null,
          selectedDepartmentId: null,
          selectedDoctorId: null,
          selectedSlot: null,
          selectedClinicName: '',
          selectedClinicAddress: '',
          selectedClinicPhone: '',
          selectedDepartmentName: '',
          selectedDoctorName: '',
          selectedDoctorAvatar: '',
          selectedDoctorTitle: '',
          selectedDoctorSpecialty: '',
          selectedDoctorInitial: '',
          departments: [],
          doctors: [],
          timeSlots: [],
          calendarDates: [],
          currentSlots: [],
          periodGroups: [],
          selectedDate: '',
          selectedDateTitle: '',
          selectedDateAvailableCount: 0,
          availableDateCount: 0
        })
        setTimeout(() => {
          wx.navigateTo({ url: '/pages/appointments/appointments' })
        }, 1500)
      } else {
        wx.showToast({ title: result.message || (rescheduleAppointmentId ? '改约失败' : '预约失败'), icon: 'none' })
      }
    } catch (error: any) {
      console.error(rescheduleAppointmentId ? '改约失败:' : '预约失败:', error)
      wx.showToast({ title: error?.message || (rescheduleAppointmentId ? '改约失败' : '预约失败'), icon: 'none' })
    } finally {
      this.setData({ loading: false })
    }
  },

  // 上一步
  goBack() {
    const currentStep = this.data.step
    if (currentStep === 5) {
      const stepMeta = this.getStepMeta(4, this.data.isReschedule)
      this.setData({ step: 4, stepTitle: stepMeta.title, stepHint: stepMeta.hint })
      return
    }
    if (this.data.isReschedule) {
      // 改约只允许在时段与确认页间切换；从第 4 步退出时回到预约记录。
      wx.navigateTo({ url: '/pages/appointments/appointments' })
      return
    }
    if (currentStep > 1) {
      const nextStep = currentStep - 1
      const stepMeta = this.getStepMeta(nextStep, false)
      this.setData({ step: nextStep, stepTitle: stepMeta.title, stepHint: stepMeta.hint })
    }
  },

  goToMyAppointments() {
    wx.navigateTo({ url: '/pages/appointments/appointments' })
  }
})
