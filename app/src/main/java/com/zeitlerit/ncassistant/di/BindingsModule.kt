package com.zeitlerit.ncassistant.di

import com.zeitlerit.ncassistant.data.auth.CachingCredentialStorage
import com.zeitlerit.ncassistant.data.auth.CredentialStorage
import com.zeitlerit.ncassistant.data.auth.NextcloudSsoManager
import com.zeitlerit.ncassistant.data.auth.SessionMonitor
import com.zeitlerit.ncassistant.data.auth.SsoAccountManager
import com.zeitlerit.ncassistant.data.auth.SsoLoginManager
import com.zeitlerit.ncassistant.data.auth.UnauthorizedListener
import com.zeitlerit.ncassistant.data.local.CachedFiles
import com.zeitlerit.ncassistant.data.local.LocalFiles
import com.zeitlerit.ncassistant.data.local.TaskShortcuts
import com.zeitlerit.ncassistant.data.repository.AppForeground
import com.zeitlerit.ncassistant.data.repository.AppVisibility
import com.zeitlerit.ncassistant.ui.launch.LauncherTaskShortcuts
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

@Module
@InstallIn(SingletonComponent::class)
abstract class BindingsModule {
    @Binds
    abstract fun bindCredentialStorage(impl: CachingCredentialStorage): CredentialStorage

    @Binds
    abstract fun bindSsoAccountManager(impl: NextcloudSsoManager): SsoAccountManager

    @Binds
    abstract fun bindSsoLoginManager(impl: NextcloudSsoManager): SsoLoginManager

    @Binds
    abstract fun bindUnauthorizedListener(impl: SessionMonitor): UnauthorizedListener

    @Binds
    abstract fun bindAppForeground(impl: AppVisibility): AppForeground

    @Binds
    abstract fun bindTaskShortcuts(impl: LauncherTaskShortcuts): TaskShortcuts

    @Binds
    abstract fun bindCachedFiles(impl: LocalFiles): CachedFiles

    @Binds
    abstract fun bindLocalFileAccess(
        impl: com.zeitlerit.ncassistant.data.local.LocalFiles,
    ): com.zeitlerit.ncassistant.data.local.LocalFileAccess

    @Binds
    abstract fun bindVoiceRecorder(
        impl: com.zeitlerit.ncassistant.data.local.AudioRecorder,
    ): com.zeitlerit.ncassistant.data.local.VoiceRecorder
}
