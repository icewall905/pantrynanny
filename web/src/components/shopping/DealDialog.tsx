import { useTranslation } from 'react-i18next'
import type { Offer } from '../../api/offers'
import { OfferFacts } from '../offers/OfferDetail'
import { Button, Modal } from '../ui'

/** Close-up of the offer hinted next to a list item; only "Buy here" links the item to it. */
export function DealDialog({ offer, logo, onClose, onBuy }: { offer: Offer; logo?: string | null; onClose: () => void; onBuy: () => void }) {
  const { t } = useTranslation()
  return (
    <Modal
      open
      onClose={onClose}
      title={offer.product_name}
      footer={
        <>
          <Button onClick={onClose}>{t('common.cancel')}</Button>
          <Button
            variant="primary"
            onClick={() => {
              onBuy()
              onClose()
            }}
          >
            {t('shopping.buyHere')}
          </Button>
        </>
      }
    >
      <div className="space-y-4 pb-2">
        <OfferFacts offer={offer} logo={logo} />
      </div>
    </Modal>
  )
}
