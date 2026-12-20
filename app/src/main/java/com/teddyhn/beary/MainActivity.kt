package com.teddyhn.beary

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.teddyhn.beary.data.local.BearyDatabase
import com.teddyhn.beary.data.local.RoomDiaryRepository
import com.teddyhn.beary.ui.BearyApp
import com.teddyhn.beary.ui.theme.BearyTheme

class MainActivity : ComponentActivity() {

    private val repository by lazy {
        RoomDiaryRepository(BearyDatabase.create(this).diaryDao())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            BearyTheme {
                BearyApp(repository = repository)
            }
        }
    }
}
