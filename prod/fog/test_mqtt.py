# /// script
# requires-python = ">=3.9"
# dependencies = [
#     "paho-mqtt>=2.0.0",
#     "tabulate",  # Added for pretty printing the final table (optional, but nice)
# ]
# ///
import paho.mqtt.client as mqtt
import time
import json
import random
import statistics
import sys

# --- Configuration ---
BROKER_ADDRESS = "localhost"
BROKER_PORT = 1883
TOPIC_TEST = "load_test/measurement"
CLIENT_ID = f"python-tester-{random.randint(0, 1000)}"

# --- Test Levels ---
# The script will run these sequentially
TEST_LEVELS = [
    100,      # Warm-up
    1000,     # Low Load
    5000,     # Mid Load
    10000,    # Stress Load
    # 50000   # Breaking Point (Uncomment if you are ready for heavy load!)
]

# Global variables
received_messages = []
is_test_active = False

# --- MQTT Callbacks ---

def on_connect(client, userdata, flags, rc, properties=None):
    if rc == 0:
        print(f"[MQTT] Connected to {BROKER_ADDRESS}:{BROKER_PORT}")
        client.subscribe(TOPIC_TEST, qos=1)
    else:
        print(f"[MQTT] Connection failed: {rc}")

def on_message(client, userdata, msg):
    """
    Receives message and records timestamp if test is active.
    """
    global received_messages, is_test_active
    
    if not is_test_active:
        return

    consume_ts = time.time()
    
    try:
        payload = json.loads(msg.payload.decode())
        pub_ts = payload.get("ts")
        msg_id = payload.get("id")

        if pub_ts is not None:
            received_messages.append({
                "id": msg_id,
                "rtt_ms": (consume_ts - pub_ts) * 1000.0,
                "pub_ts": pub_ts,
                "consume_ts": consume_ts
            })
    except Exception:
        pass # Ignore malformed messages during stress

# --- Core Logic ---

def run_single_level(client, num_messages):
    """
    Runs a single load test for 'num_messages'.
    Returns a dictionary of statistics.
    """
    global received_messages, is_test_active
    
    # 1. Reset State
    received_messages = []
    is_test_active = True
    print(f"\n--- Starting Level: {num_messages} messages ---")
    
    # 2. Start Timer & Publish
    start_time = time.time()
    
    for i in range(num_messages):
        payload = {
            "id": i + 1,
            "ts": time.time(),
            "data": "x" * 50  # 50 bytes padding
        }
        client.publish(TOPIC_TEST, json.dumps(payload), qos=1)
        
        # Micro-sleep to prevent local OS socket buffer overflow on huge counts
        if num_messages > 5000:
            if i % 100 == 0: time.sleep(0.001)

    print(f"   -> Published {num_messages} messages. Waiting for receipt...")

    # 3. Wait for completion (with dynamic timeout)
    # Timeout = 5s base + 0.5ms per message allowance
    timeout = 5 + (num_messages * 0.002) 
    wait_start = time.time()
    
    while len(received_messages) < num_messages:
        if (time.time() - wait_start) > timeout:
            print(f"   [!] Timeout reached. Received {len(received_messages)}/{num_messages}")
            break
        time.sleep(0.1)

    total_elapsed = time.time() - start_time
    is_test_active = False # Stop recording

    # 4. Calculate Stats
    count = len(received_messages)
    if count == 0:
        return None

    rtts = [m["rtt_ms"] for m in received_messages]
    
    stats = {
        "Level": num_messages,
        "Received": count,
        "Loss %": round(((num_messages - count) / num_messages) * 100, 2),
        "Duration (s)": round(total_elapsed, 2),
        "Throughput (msg/s)": round(count / total_elapsed, 2),
        "Avg RTT (ms)": round(statistics.mean(rtts), 2),
        "Min RTT (ms)": round(min(rtts), 2),
        "Max RTT (ms)": round(max(rtts), 2),
        "Std Dev (ms)": round(statistics.stdev(rtts), 2) if count > 1 else 0
    }

    # 5. Save specific log for this level
    log_filename = f"results_level_{num_messages}.csv"
    with open(log_filename, "w") as f:
        f.write("msg_id,pub_ts,consume_ts,rtt_ms\n")
        for m in received_messages:
            f.write(f"{m['id']},{m['pub_ts']:.6f},{m['consume_ts']:.6f},{m['rtt_ms']:.4f}\n")
    
    print(f"   -> Done. Stats: Avg {stats['Avg RTT (ms)']}ms | Throughput {stats['Throughput (msg/s)']} msg/s")
    return stats

def print_final_summary(results):
    """Prints a comparative table of all test levels."""
    print("\n" + "="*85)
    print(" " * 30 + "FINAL LOAD TEST SUMMARY")
    print("="*85)
    
    # Table Header
    headers = ["Level", "Received", "Loss %", "Duration(s)", "Throughput(m/s)", "Avg RTT", "Max RTT", "Std Dev"]
    row_fmt = "{:<10} {:<10} {:<10} {:<12} {:<16} {:<10} {:<10} {:<10}"
    print(row_fmt.format(*headers))
    print("-" * 85)

    for r in results:
        if r:
            print(row_fmt.format(
                r["Level"], r["Received"], f"{r['Loss %']}%", r["Duration (s)"],
                r["Throughput (msg/s)"], f"{r['Avg RTT (ms)']}", f"{r['Max RTT (ms)']}", 
                f"{r['Std Dev (ms)']}"
            ))
        else:
            print("Test Failed for this level.")
    print("="*85)

# --- Main Execution ---

def run_suite():
    # Setup MQTT Client
    client = mqtt.Client(mqtt.CallbackAPIVersion.VERSION2, client_id=CLIENT_ID, protocol=mqtt.MQTTv5)
    client.on_connect = on_connect
    client.on_message = on_message
    
    try:
        client.connect(BROKER_ADDRESS, BROKER_PORT, keepalive=60)
        client.loop_start()
        time.sleep(2) # Stabilize connection

        all_results = []

        for level in TEST_LEVELS:
            stats = run_single_level(client, level)
            all_results.append(stats)
            
            # Cooldown period to let broker flush buffers/queues
            print("   -> Cooling down for 2 seconds...")
            time.sleep(2)

        print_final_summary(all_results)

    except KeyboardInterrupt:
        print("\nTest Suite Interrupted.")
    except Exception as e:
        print(f"Critical Error: {e}")
    finally:
        client.loop_stop()
        client.disconnect()
        print("Test Suite Completed.")

if __name__ == "__main__":
    run_suite()