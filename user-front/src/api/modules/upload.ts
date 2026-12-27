import { useUserStore } from '@/stores/user';
import { API_BASE_URL } from '@/config/env';

export function uploadImage(filePath: string, chat=false): Promise<string> {
  return new Promise((resolve, reject) => {
    const userStore = useUserStore();
    uni.uploadFile({
      url: API_BASE_URL + (chat?'/api/u/chat/attachment':'/api/u/file/upload'),
      filePath,
      name: 'file',
      header: {
        Authorization: `Bearer ${userStore.token}`
      },
      success: (res) => {
        if (res.statusCode === 200) {
          try {
            const data = JSON.parse(res.data);
            if (data.code === 0 && data.data) {
              resolve(data.data);
            } else {
              reject(new Error(data.msg || '上传失败'));
            }
          } catch {
            reject(new Error('解析失败'));
          }
        } else {
          reject(new Error('HTTP ' + res.statusCode));
        }
      },
      fail: reject
    });
  });
}
