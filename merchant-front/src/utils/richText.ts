import DOMPurify from 'dompurify'

export function cleanDescription(html: string): string {
  return DOMPurify.sanitize(html, {
    ALLOWED_TAGS: ['p','span','div','b','i','strong','em','u','s','strike','ol','ul','li',
      'blockquote','h1','h2','h3','h4','h5','h6','pre','code','br','hr','img','a',
      'table','tbody','thead','tr','td','th','sub','sup'],
    ALLOWED_ATTR: ['src','alt','title','href','width','height','colspan','rowspan'],
    ALLOW_DATA_ATTR: false,
    ALLOWED_URI_REGEXP: /^(?:https?:|\/(?!\/)|#)/i
  })
}
