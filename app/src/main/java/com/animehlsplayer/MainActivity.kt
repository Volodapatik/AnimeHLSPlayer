package com.animehlsplayer

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.animehlsplayer.databinding.ActivityMainBinding
import com.animehlsplayer.network.StreamParser
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Дефолтне тестове посилання
        binding.urlEditText.setText(getString(R.string.default_test_url))

        binding.watchButton.setOnClickListener {
            val url = binding.urlEditText.text?.toString()?.trim().orEmpty()
            if (url.isBlank()) {
                Toast.makeText(this, "Введіть посилання", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            resolveAndPlay(url)
        }

        binding.testButton.setOnClickListener {
            binding.urlEditText.setText(getString(R.string.default_test_url))
            resolveAndPlay(getString(R.string.default_test_url))
        }
    }

    private fun resolveAndPlay(pageOrStreamUrl: String) {
        binding.progressBar.visibility = View.VISIBLE
        binding.statusText.text = getString(R.string.loading)
        binding.watchButton.isEnabled = false
        binding.testButton.isEnabled = false

        lifecycleScope.launch {
            try {
                val streamUrl = if (StreamParser.isDirectM3u8(pageOrStreamUrl)) {
                    pageOrStreamUrl
                } else {
                    StreamParser.extractHlsUrl(pageOrStreamUrl)
                }

                if (streamUrl.isNullOrBlank()) {
                    binding.statusText.text = getString(R.string.error_no_stream)
                    Toast.makeText(this@MainActivity, R.string.error_no_stream, Toast.LENGTH_LONG).show()
                } else {
                    binding.statusText.text = ""
                    startPlayer(streamUrl)
                }
            } catch (e: Exception) {
                binding.statusText.text = getString(R.string.error_network) + ": ${e.message}"
                Toast.makeText(this@MainActivity, R.string.error_network, Toast.LENGTH_LONG).show()
            } finally {
                binding.progressBar.visibility = View.GONE
                binding.watchButton.isEnabled = true
                binding.testButton.isEnabled = true
            }
        }
    }

    private fun startPlayer(hlsUrl: String) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            putExtra(PlayerActivity.EXTRA_STREAM_URL, hlsUrl)
        }
        startActivity(intent)
    }
}
