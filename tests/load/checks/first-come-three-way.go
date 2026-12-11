// Test-only driver. Each arrival is scheduled independently of earlier HTTP responses.
package main

import (
	"encoding/csv"
	"io"
	"log"
	"net/http"
	"os"
	"strconv"
	"strings"
	"sync"
	"time"
)

type result struct {
	target time.Time
	sent   time.Time
	done   time.Time
	status int
	failed bool
}

func main() {
	rate, err := strconv.Atoi(os.Getenv("RATE"))
	if err != nil || rate <= 0 {
		log.Fatal("RATE must be positive")
	}
	data, err := os.ReadFile("/run-input/tokens.txt")
	if err != nil {
		log.Fatal(err)
	}
	tokens := strings.Fields(string(data))
	url := os.Getenv("ENTRY_URL")
	results := make([]result, len(tokens))
	transport := http.DefaultTransport.(*http.Transport).Clone()
	transport.MaxIdleConns = len(tokens)
	transport.MaxIdleConnsPerHost = len(tokens)
	defer transport.CloseIdleConnections()
	client := &http.Client{Transport: transport, Timeout: 30 * time.Second}
	var workers sync.WaitGroup
	start := time.Now().Add(100 * time.Millisecond)
	for i, token := range tokens {
		target := start.Add(time.Duration(i) * time.Second / time.Duration(rate))
		time.Sleep(time.Until(target))
		workers.Add(1)
		go func() {
			defer workers.Done()
			req, err := http.NewRequest(http.MethodPost, url, nil)
			if err != nil {
				log.Fatal(err)
			}
			req.Header.Set("Authorization", "Bearer "+token)
			sent := time.Now()
			status := 0
			response, err := client.Do(req)
			if err == nil {
				status = response.StatusCode
				_, err = io.Copy(io.Discard, response.Body)
				response.Body.Close()
			}
			results[i] = result{target, sent, time.Now(), status, err != nil}
		}()
	}
	workers.Wait()

	out, err := os.Create("/run-input/requests.csv")
	if err != nil {
		log.Fatal(err)
	}
	defer out.Close()
	csvWriter := csv.NewWriter(out)
	csvWriter.Write([]string{"user", "sent_unix_ms", "send_lag_ms", "response_ms", "status", "failed"})
	for i, r := range results {
		csvWriter.Write([]string{
			strconv.Itoa(i + 1),
			strconv.FormatInt(r.sent.UnixMilli(), 10),
			strconv.FormatFloat(float64(r.sent.Sub(r.target))/float64(time.Millisecond), 'f', 3, 64),
			strconv.FormatFloat(float64(r.done.Sub(r.sent))/float64(time.Millisecond), 'f', 3, 64),
			strconv.Itoa(r.status),
			strconv.FormatBool(r.failed),
		})
	}
	csvWriter.Flush()
	if err := csvWriter.Error(); err != nil {
		log.Fatal(err)
	}
}
