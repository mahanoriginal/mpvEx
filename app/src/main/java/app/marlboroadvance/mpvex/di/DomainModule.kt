package app.marlboroadvance.mpvex.di

import app.marlboroadvance.mpvex.domain.enhancer.EnhancerManager
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val domainModule = module {
  single { EnhancerManager(androidContext()) }
}
