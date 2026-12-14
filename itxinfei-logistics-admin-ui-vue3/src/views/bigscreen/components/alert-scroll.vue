<template>
  <div class="bs-alert">
    <div v-if="!alarms.length" class="bs-alert__empty">暂无实时告警</div>
    <div v-else class="bs-alert__viewport bs-scroll">
      <div class="bs-alert__track" :class="{ 'is-scrolling': alarms.length >= 6 }">
        <div v-for="(item, key) in doubled" :key="`${item.id}-${key}`" class="bs-alert__item">
          <span class="bs-alert__tag" :class="tagClass(item.alarmType)">{{ alarmTypeText(item.alarmType) }}</span>
          <span class="bs-alert__content">{{ item.alarmContent || "运输过程异常，请及时关注" }}</span>
          <span class="bs-alert__time">{{ (item.alarmTime || item.createTime || "").slice(5, 19) }}</span>
          <i v-if="item.status === AlarmHandleStatus.PENDING" class="bs-alert__dot" title="未处理" />
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed } from "vue";
import { alarmTypeText, AlarmHandleStatus, isGpsAlarm, type AlarmRecord } from "@/api/alarm";

defineOptions({ name: "AlertScroll" });

const props = defineProps<{
  alarms: AlarmRecord[];
}>();

// 复制一份用于无缝滚动（CSS 位移 -50% 恰好回到起点）
const doubled = computed(() => [...props.alarms, ...props.alarms]);

// GPS / 人工两类标签配色，统一走 api/alarm 的语义判定，禁止裸比数字段
const tagClass = (code?: number) => (isGpsAlarm(code) ? "bs-alert__tag--gps" : "bs-alert__tag--manual");
</script>

<style scoped lang="scss">
.bs-alert {
  height: 100%;

  &__empty {
    display: flex;
    align-items: center;
    justify-content: center;
    height: 100%;
    font-size: var(--bs-fs-13);
    color: var(--bs-text-dim);
    letter-spacing: 0.08em;
  }

  &__viewport {
    height: 100%;
    overflow: hidden;
    /* 无缝滚动的列表在上下边缘会被切半行，用渐隐把它做成"继续滚动"的暗示 */
    mask-image: linear-gradient(180deg, transparent 0, #000 var(--bs-s8), #000 calc(100% - var(--bs-s8)), transparent 100%);
  }

  /* 滚动本身是信息密度需要（清单会越堆越长），缓速平移即可，不加闪烁强调 */
  &__track.is-scrolling {
    animation: bs-scroll-up 22s linear infinite;

    &:hover {
      animation-play-state: paused;
    }
  }

  &__item {
    display: grid;
    /* 时间列固定、消息列吃掉剩余：flex 下时间会顶着右边缘，未处理点被挤出面板 */
    grid-template-columns: 70px minmax(0, 1fr) 84px 6px;
    gap: var(--bs-s5);
    align-items: center;
    height: 38px;
    padding: 0 var(--bs-s4);
    font-size: var(--bs-fs-13);
    border-bottom: 1px solid var(--bs-hairline);
    border-radius: var(--bs-radius-sm);

    &:hover {
      background: var(--bs-tint-6);
    }
  }

  /* 类型标签：淡底无边框，颜色只作分类线索 */
  &__tag {
    justify-self: start;
    padding: var(--bs-s1) var(--bs-s4);
    font-size: var(--bs-fs-11);
    line-height: 18px;
    letter-spacing: 0.04em;
    white-space: nowrap;
    border-radius: var(--bs-radius-sm);

    &--gps {
      color: var(--bs-text-bad);
      background: var(--bs-red-14);
    }

    &--manual {
      color: var(--bs-text-warn);
      background: var(--bs-warn-13);
    }
  }

  &__content {
    min-width: 0;
    overflow: hidden;
    text-overflow: ellipsis;
    color: var(--bs-text-body);
    white-space: nowrap;
  }

  &__time {
    font-family: var(--bs-font-num);
    font-size: var(--bs-fs-12);
    font-variant-numeric: tabular-nums;
    color: var(--bs-text-mute);
    text-align: right;
    white-space: nowrap;
  }

  &__dot {
    justify-self: end;
    width: 6px;
    height: 6px;
    background: var(--bs-red);
    border-radius: 50%;
    box-shadow: var(--bs-dot-halo);
  }
}
</style>
