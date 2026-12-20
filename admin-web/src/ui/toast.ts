import { ElMessage } from 'element-plus'

// Art Design Pro uses the same Element Plus message stack across workspaces.
export const toast = {
  success: (message: string) => ElMessage({ message, type: 'success', duration: 3200 }),
  error: (message: string) => ElMessage({ message, type: 'error', duration: 4500, showClose: true }),
}
