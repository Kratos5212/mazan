import { Share, SquarePlus } from 'lucide-preact'
import { t } from '../i18n'
import { Card, Page, TopBar } from '../ui/kit'
import { isEmbedded } from '../platform'

export function Install() {
  return (
    <Page sub>
      <TopBar title={t('install_title')} />
      <Card>
        <p style={{ margin: 0 }}>{t('install_why')}</p>
        <ol class="steps" style={{ marginTop: '8px' }}>
          <li>{t('install_step1')}</li>
          <li><span>{t('install_step2')} <Share aria-hidden="true" /></span></li>
          <li><span>{t('install_step3')} <SquarePlus aria-hidden="true" /></span></li>
          <li>{t('install_step4')}</li>
        </ol>
      </Card>
      {isEmbedded() && <div class="banner warn"><p>{t('preview_note')}</p></div>}
      <p class="small muted" style={{ margin: '4px' }}>{t('install_android')}</p>
    </Page>
  )
}
