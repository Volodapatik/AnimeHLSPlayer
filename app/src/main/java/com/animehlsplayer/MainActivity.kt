package com.animehlsplayer

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.animehlsplayer.databinding.ActivityMainBinding
import com.animehlsplayer.network.StreamParser
import com.google.android.material.chip.Chip
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var currentEpisodes: List<StreamParser.Episode> = emptyList()
    private var selectedEpisode: Int? = null
    private var currentPageUrl: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Актуальне тестове посилання (старий slug 3012 дає 404)
        binding.urlEditText.setText(getString(R.string.default_test_url))

        binding.watchButton.setOnClickListener {
            val url = binding.urlEditText.text?.toString()?.trim().orEmpty()
            if (url.isBlank()) {
                Toast.makeText(this, "Введіть посилання", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            resolveAndPlay(url, selectedEpisode)
        }

        binding.testButton.setOnClickListener {
            val test = getString(R.string.default_test_url)
            binding.urlEditText.setText(test)
            loadEpisodesFor(test)
        }

        binding.loadEpisodesButton.setOnClickListener {
            val url = binding.urlEditText.text?.toString()?.trim().orEmpty()
            if (url.isBlank()) {
                Toast.makeText(this, "Введіть посилання на тайтл", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            loadEpisodesFor(url)
        }

        // Авто-завантаження серій для дефолтного URL
        loadEpisodesFor(getString(R.string.default_test_url))
    }

    private fun loadEpisodesFor(pageUrl: String) {
        currentPageUrl = pageUrl
        binding.progressBar.visibility = View.VISIBLE
        binding.statusText.text = "Завантаження списку серій…"
        binding.episodeChipGroup.removeAllViews()
        binding.episodesLabel.visibility = View.GONE
        binding.episodeScroll.visibility = View.GONE
        selectedEpisode = null

        lifecycleScope.launch {
            try {
                val info = StreamParser.loadEpisodes(pageUrl)
                currentEpisodes = info?.episodes.orEmpty()

                if (currentEpisodes.isEmpty()) {
                    binding.statusText.text = "Серії не знайдено — можна натиснути «Дивитися» напряму"
                } else {
                    binding.statusText.text = info?.title?.let { "$it — ${currentEpisodes.size} серій" }
                        ?: "Знайдено ${currentEpisodes.size} серій"
                    renderEpisodeChips(currentEpisodes)
                }
            } catch (e: Exception) {
                binding.statusText.text = "Помилка: ${e.message}"
            } finally {
                binding.progressBar.visibility = View.GONE
            }
        }
    }

    private fun renderEpisodeChips(episodes: List<StreamParser.Episode>) {
        binding.episodeChipGroup.removeAllViews()
        binding.episodesLabel.visibility = View.VISIBLE
        binding.episodeScroll.visibility = View.VISIBLE

        episodes.forEach { ep ->
            val chip = Chip(this).apply {
                text = ep.number.toString()
                isCheckable = true
                isClickable = true
                setTextColor(getColor(R.color.white))
                chipBackgroundColor = getColorStateList(R.color.surface_dark)
                setOnClickListener {
                    selectedEpisode = ep.number
                    // Uncheck others
                    for (i in 0 until binding.episodeChipGroup.childCount) {
                        (binding.episodeChipGroup.getChildAt(i) as? Chip)?.isChecked = false
                    }
                    isChecked = true
                    resolveAndPlay(currentPageUrl.ifBlank {
                        binding.urlEditText.text?.toString()?.trim().orEmpty()
                    }, ep.number)
                }
            }
            binding.episodeChipGroup.addView(chip)
        }
    }

    private fun resolveAndPlay(pageOrStreamUrl: String, episode: Int?) {
        binding.progressBar.visibility = View.VISIBLE
        binding.statusText.text = getString(R.string.loading)
        binding.watchButton.isEnabled = false
        binding.testButton.isEnabled = false
        binding.loadEpisodesButton.isEnabled = false

        lifecycleScope.launch {
            try {
                val streamUrl = if (StreamParser.isDirectM3u8(pageOrStreamUrl)) {
                    pageOrStreamUrl
                } else {
                    StreamParser.extractHlsUrl(pageOrStreamUrl, episode)
                }

                if (streamUrl.isNullOrBlank()) {
                    binding.statusText.text = getString(R.string.error_no_stream)
                    Toast.makeText(this@MainActivity, R.string.error_no_stream, Toast.LENGTH_LONG).show()
                } else {
                    binding.statusText.text = "Потік знайдено"
                    startPlayer(streamUrl)
                }
            } catch (e: Exception) {
                binding.statusText.text = getString(R.string.error_network) + ": ${e.message}"
                Toast.makeText(this@MainActivity, R.string.error_network, Toast.LENGTH_LONG).show()
            } finally {
                binding.progressBar.visibility = View.GONE
                binding.watchButton.isEnabled = true
                binding.testButton.isEnabled = true
                binding.loadEpisodesButton.isEnabled = true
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
