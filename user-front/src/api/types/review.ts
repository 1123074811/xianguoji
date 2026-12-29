export interface ReviewVO {
  id: number;
  productId: number;
  userName: string;
  userAvatar: string;
  rating: number;
  freshnessRating?: number;
  valueRating?: number;
  packageRating?: number;
  content: string;
  images: string[];
  isAnonymous: number;
  followup?:string;
  merchantReply?: string;
  repliedAt?: string;
  createdAt: string;
}
export interface ReviewSummaryVO {
  totalCount: number;
  avgRating: number | null;
  goodCount: number;
  middleCount: number;
  badCount: number;
  withImageCount: number;
}
export interface ReviewSubmitDto {
  orderId: number;
  orderItemId: number;
  rating: number;
  freshnessRating?: number;
  valueRating?: number;
  packageRating?: number;
  content: string;
  images?: string[];
  isAnonymous?: number;
}

export interface PendingReviewItemVO {
  id: number;
  orderId: number;
  productId: number;
  skuId: number;
  productName: string;
  specName: string;
  image: string;
  price: string;
  originalPrice: string;
  quantity: number;
  subtotal: string;
  isReviewed: number;
}
